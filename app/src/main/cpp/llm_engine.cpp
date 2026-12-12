#include "llm_engine.h"

#include <algorithm>

#include "common.h"
#include "ggml_setup.h"
#include "sampling.h"
#include "utf8.h"

namespace pdfai {
namespace {

constexpr int BATCH_SIZE = 512;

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

LoadStatus LlmEngine::load(const std::string &path, int context_tokens,
                           const std::function<bool(float)> &progress) {
    std::lock_guard<std::mutex> lock(mutex_);
    free_all();

    ProgressAdapter adapter{&progress};
    llama_model_params model_params = llama_model_default_params();
    model_params.progress_callback = on_load_progress;
    model_params.progress_callback_user_data = &adapter;
    model_ = llama_model_load_from_file(path.c_str(), model_params);
    if (model_ == nullptr) return LoadStatus::BadModel;

    const int threads = fast_core_count();
    llama_context_params params = llama_context_default_params();
    const int trained = llama_model_n_ctx_train(model_);
    params.n_ctx = static_cast<uint32_t>(trained > 0 ? std::min(context_tokens, trained) : context_tokens);
    params.n_batch = BATCH_SIZE;
    params.n_ubatch = BATCH_SIZE;
    params.n_threads = threads;
    params.n_threads_batch = threads;
    // Flash attention lets the cache be stored in 8 bits: half the memory, so longer pages fit.
    params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
    params.type_k = GGML_TYPE_Q8_0;
    params.type_v = GGML_TYPE_Q8_0;
    context_ = llama_init_from_model(model_, params);
    if (context_ == nullptr) {
        // Some models do not support a quantized cache; retry with the default one.
        params.type_k = GGML_TYPE_F16;
        params.type_v = GGML_TYPE_F16;
        context_ = llama_init_from_model(model_, params);
    }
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
    for (size_t i = 0; i < tokens.size(); i += BATCH_SIZE) {
        const size_t count = std::min(tokens.size() - i, static_cast<size_t>(BATCH_SIZE));
        batch.clear();
        for (size_t j = 0; j < count; j++) {
            const bool logits = last_logits && i + j == tokens.size() - 1;
            batch.add(tokens[i + j], start + static_cast<llama_pos>(i + j), 0, logits);
        }
        const int result = llama_process(context_, LLAMA_PROCESS_TYPE_DECODE, batch.get());
        if (result != 0) return result;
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
