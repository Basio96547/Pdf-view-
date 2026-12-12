#pragma once

// A GGUF language model run with llama.cpp. Requests are independent questions; the key-value
// cache is reused for the part of a prompt that matches the previous one (same page, same
// instructions), which skips most of the prompt processing for follow-up questions.

#include <atomic>
#include <functional>
#include <mutex>
#include <string>
#include <vector>

#include "chat.h"
#include "llama.h"

namespace pdfai {

enum class LlmStatus { Ok = 0, NotLoaded = 1, PromptTooLong = 2, DecodeFailed = 3, Cancelled = 4 };

enum class LoadStatus { Ok = 0, BadModel = 1, NoContext = 2 };

struct GenerateOptions {
    int max_tokens = 1024;
    float temperature = 0.4f;
    int top_k = 40;
    float top_p = 0.95f;
    float min_p = 0.05f;
    float repeat_penalty = 1.1f;
};

class LlmEngine {
public:
    ~LlmEngine();

    // Loads the model, replacing the current one. [progress] gets 0..1 and may return false to stop.
    // With [use_gpu] the layers go to the GPU when the phone has one ggml can use (OpenCL), and the
    // model falls back to the CPU when that fails.
    LoadStatus load(const std::string &path, int context_tokens, bool use_gpu,
                    const std::function<bool(float)> &progress);

    // Caps how busy the GPU may be, from 10 to 100 percent: after each step on the GPU the engine
    // pauses so the GPU is idle for the rest of the time. The phone then keeps the GPU at lower
    // clocks and cooler, which apps cannot set directly.
    void set_gpu_limit(int percent) { gpu_limit_.store(percent < 10 ? 10 : (percent > 100 ? 100 : percent)); }

    // Context size of the loaded model in tokens (may be less than asked when memory is short).
    int context_size() const { return context_ == nullptr ? 0 : static_cast<int>(llama_n_ctx(context_)); }

    // The GPU the loaded model runs on, or "" when it runs on the CPU.
    std::string gpu_name() const { return gpu_name_; }

    // Streams the answer as pieces that always end on a complete UTF-8 character. [on_text]
    // returns false to stop.
    LlmStatus generate(const std::string &user_prompt, const GenerateOptions &options,
                       const std::function<bool(const std::string &)> &on_text);

    void cancel() { cancel_.store(true); }
    void unload();

private:
    std::string format(const std::string &user_prompt) const;
    int decode(const llama_tokens &tokens, llama_pos start, bool last_logits);
    void free_all();

    std::mutex mutex_;
    llama_model *model_ = nullptr;
    llama_context *context_ = nullptr;
    common_chat_templates_ptr templates_;
    // Tokens currently held in the key-value cache (sequence 0).
    llama_tokens cached_;
    std::string gpu_name_;
    std::atomic<int> gpu_limit_{100};
    std::atomic<bool> cancel_{false};
};

}  // namespace pdfai
