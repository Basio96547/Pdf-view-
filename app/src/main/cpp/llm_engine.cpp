#include "llm_engine.h"

#include <algorithm>
#include <chrono>
#include <thread>

#include "common.h"
#include "ggml_setup.h"
#include "sampling.h"
#include "utf8.h"

namespace pdfai {
namespace {

constexpr int BATCH_SIZE = 512;
// On the GPU the prompt is processed in smaller steps: the GPU also draws the screen, and short
// bursts leave it room for every frame, so scrolling and animations stay smooth while it works.
constexpr int GPU_UBATCH_SIZE = 128;
// The smallest context worth running: a page and a short answer.
constexpr int MIN_CONTEXT = 4096;

// The first GPU device ggml registered (OpenCL), or null when there is none.
ggml_backend_dev_t find_gpu() {
    for (size_t i = 0; i < ggml_backend_dev_count(); i++) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        const auto type = ggml_backend_dev_type(dev);
        if (type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU) return dev;
    }
    return nullptr;
}

bool should_abort(void *data) { return static_cast<std::atomic<bool> *>(data)->load(); }

struct ProgressAdapter {
    const std::function<bool(float)> *callback;
};

bool on_load_progress(float progress, void *data) {
    const auto *adapter = static_cast<ProgressAdapter *>(data);
    return adapter->callback == nullptr || !*adapter->callback || (*adapter->callback)(progress);
}

}  // namespace

LlmEngine::~LlmEngine() { free_all(); }

void LlmEngine::free_all() {
    templates_.reset();
    cached_.clear();
    gpu_name_.clear();
    if (context_ != nullptr) {
        llama_free(context_);
        context_ = nullptr;
    }
    if (model_ != nullptr) {
        llama_model_free(model_);
        model_ = nullptr;
    }
}

void LlmEngine::unload() {
    cancel_.store(true);
    std::lock_guard<std::mutex> lock(mutex_);
    free_all();
}

LoadStatus LlmEngine::load(const std::string &path, int context_tokens, bool use_gpu,
                           const std::function<bool(float)> &progress) {
    std::lock_guard<std::mutex> lock(mutex_);
    free_all();

    ggml_backend_dev_t gpu = use_gpu ? find_gpu() : nullptr;
    ProgressAdapter adapter{&progress};

    // Tries one placement: every layer on the GPU, or all on the CPU.
    auto try_load = [&](bool on_gpu) -> LoadStatus {
        free_all();
        llama_model_params model_params = llama_model_default_params();
        model_params.progress_callback = on_load_progress;
        model_params.progress_callback_user_data = &adapter;
        ggml_backend_dev_t devices[] = {gpu, nullptr};
        if (on_gpu) {
            model_params.devices = devices;
            model_params.n_gpu_layers = -1;
        } else {
            model_params.n_gpu_layers = 0;
        }
        model_ = llama_model_load_from_file(path.c_str(), model_params);
        if (model_ == nullptr) return LoadStatus::BadModel;

        // With the GPU doing the heavy work, fewer CPU threads are needed; the free cores keep
        // the app responsive.
        const int fast = fast_core_count();
        const int threads = on_gpu ? std::max(2, fast / 2) : fast;
        llama_context_params params = llama_context_default_params();
        const int trained = llama_model_n_ctx_train(model_);
        int n_ctx = trained > 0 ? std::min(context_tokens, trained) : context_tokens;
        params.n_batch = BATCH_SIZE;
        params.n_ubatch = on_gpu ? GPU_UBATCH_SIZE : BATCH_SIZE;
        params.n_threads = threads;
        params.n_threads_batch = threads;
        // Flash attention lets the cache be stored in 8 bits: half the memory, so longer pages fit.
        params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
        // A long context needs a large cache; when it does not fit in memory, halve it and try again.
        while (context_ == nullptr) {
            params.n_ctx = static_cast<uint32_t>(n_ctx);
            params.type_k = GGML_TYPE_Q8_0;
            params.type_v = GGML_TYPE_Q8_0;
            context_ = llama_init_from_model(model_, params);
            if (context_ == nullptr) {
                // Some models (and GPUs) do not support a quantized cache; retry with the default one.
                params.type_k = GGML_TYPE_F16;
                params.type_v = GGML_TYPE_F16;
                context_ = llama_init_from_model(model_, params);
            }
            if (context_ != nullptr || n_ctx <= MIN_CONTEXT) break;
            n_ctx = std::max(MIN_CONTEXT, n_ctx / 2);
        }
        return context_ == nullptr ? LoadStatus::NoContext : LoadStatus::Ok;
    };

    LoadStatus status = LoadStatus::BadModel;
    if (gpu != nullptr) {
        status = try_load(true);
        if (status == LoadStatus::Ok) {
            gpu_name_ = ggml_backend_dev_description(gpu);
            if (gpu_name_.empty()) gpu_name_ = ggml_backend_dev_name(gpu);
        }
    }
    if (status != LoadStatus::Ok) {
        // No GPU, or the model did not fit it: the CPU always works.
        status = try_load(false);
    }
    if (status == LoadStatus::BadModel) return status;
    if (context_ == nullptr) {
        free_all();
        return LoadStatus::NoContext;
    }
    llama_set_abort_callback(context_, should_abort, &cancel_);
    templates_ = common_chat_templates_init(model_, "");
    return LoadStatus::Ok;
}

std::string LlmEngine::format(const std::string &user_prompt) const {
    common_chat_msg message;
    message.role = "user";
    message.content = user_prompt;
    // The model's own (jinja) template, with thinking turned off so answers come straight away
    // (Qwen3 and similar). Older templates fall back to llama.cpp's built-in formats.
    try {
        common_chat_templates_inputs inputs;
        inputs.messages = {message};
        inputs.add_generation_prompt = true;
        inputs.use_jinja = true;
        inputs.enable_thinking = false;
        return common_chat_templates_apply(templates_.get(), inputs).prompt.str();
    } catch (const std::exception &) {
        return common_chat_format_single(templates_.get(), {}, message, true, false);
    }
}

int LlmEngine::decode(const llama_tokens &tokens, llama_pos start, bool last_logits) {
    common_batch batch(context_);
    const bool on_gpu = !gpu_name_.empty();
    // On the GPU the steps are small, so the usage limit can pause between them.
    const size_t step = on_gpu ? GPU_UBATCH_SIZE : BATCH_SIZE;
    for (size_t i = 0; i < tokens.size(); i += step) {
        const size_t count = std::min(tokens.size() - i, step);
        batch.clear();
        for (size_t j = 0; j < count; j++) {
            const bool logits = last_logits && i + j == tokens.size() - 1;
            batch.add(tokens[i + j], start + static_cast<llama_pos>(i + j), 0, logits);
        }
        const auto started = std::chrono::steady_clock::now();
        const int result = llama_process(context_, LLAMA_PROCESS_TYPE_DECODE, batch.get());
        if (result != 0) return result;
        const int limit = gpu_limit_.load();
        if (on_gpu && limit < 100) {
            // Busy for `work`, then idle so that work / (work + rest) == limit.
            const auto work = std::chrono::steady_clock::now() - started;
            std::this_thread::sleep_for(work * (100 - limit) / limit);
        }
        cached_.insert(cached_.end(), tokens.begin() + static_cast<long>(i),
                       tokens.begin() + static_cast<long>(i + count));
    }
    return 0;
}

LlmStatus LlmEngine::generate(const std::string &user_prompt, const GenerateOptions &options,
                              const std::function<bool(const std::string &)> &on_text) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (model_ == nullptr || context_ == nullptr) return LlmStatus::NotLoaded;
    cancel_.store(false);

    const llama_tokens tokens = common_tokenize(context_, format(user_prompt), true, true);
    const int n_ctx = static_cast<int>(llama_n_ctx(context_));
    const int room = n_ctx - static_cast<int>(tokens.size()) - 4;
    if (tokens.empty() || room < 16) return LlmStatus::PromptTooLong;

    // Keep the cached part shared with the previous prompt; at least the last token is decoded
    // again so that there are logits to sample from.
    llama_memory_t memory = llama_get_memory(context_);
    size_t keep = 0;
    while (keep < cached_.size() && keep < tokens.size() && cached_[keep] == tokens[keep]) keep++;
    keep = std::min(keep, tokens.size() - 1);
    if (!llama_memory_seq_rm(memory, 0, static_cast<llama_pos>(keep), -1)) {
        llama_memory_clear(memory, false);
        keep = 0;
    }
    cached_.resize(keep);

    const llama_tokens rest(tokens.begin() + static_cast<long>(keep), tokens.end());
    if (decode(rest, static_cast<llama_pos>(keep), true) != 0) {
        llama_memory_clear(memory, false);
        cached_.clear();
        return cancel_.load() ? LlmStatus::Cancelled : LlmStatus::DecodeFailed;
    }

    common_params_sampling sampling;
    sampling.temp = options.temperature;
    sampling.top_k = options.top_k;
    sampling.top_p = options.top_p;
    sampling.min_p = options.min_p;
    sampling.penalty_repeat = options.repeat_penalty;
    sampling.penalty_last_n = 128;
    common_sampler *sampler = common_sampler_init(model_, sampling);

    const llama_vocab *vocab = llama_model_get_vocab(model_);
    const int limit = std::min(options.max_tokens, room);
    std::string pending;
    LlmStatus status = LlmStatus::Ok;
    for (int i = 0; i < limit; i++) {
        if (cancel_.load()) {
            status = LlmStatus::Cancelled;
            break;
        }
        const llama_token token = common_sampler_sample(sampler, context_, -1);
        common_sampler_accept(sampler, token, true);
        if (llama_vocab_is_eog(vocab, token)) break;

        pending += common_token_to_piece(context_, token);
        const size_t ready = complete_utf8_prefix(pending);
        if (ready > 0) {
            if (!on_text(pending.substr(0, ready))) {
                status = LlmStatus::Cancelled;
                break;
            }
            pending.erase(0, ready);
        }
        if (decode({token}, static_cast<llama_pos>(cached_.size()), true) != 0) {
            llama_memory_clear(memory, false);
            cached_.clear();
            status = cancel_.load() ? LlmStatus::Cancelled : LlmStatus::DecodeFailed;
            break;
        }
    }
    common_sampler_free(sampler);
    return status;
}

}  // namespace pdfai
