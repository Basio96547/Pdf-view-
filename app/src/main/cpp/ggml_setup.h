#pragma once

// Shared start-up for the llama.cpp and whisper.cpp bridges: both use the same libggml, whose CPU
// backend is a set of libggml-cpu-*.so variants (one per instruction set). The best one for this
// phone (for example with dot-product and int8 matrix instructions) is picked at run time.

#include <unistd.h>

#include <algorithm>
#include <cstdio>
#include <mutex>
#include <string>

#include "ggml-backend.h"

namespace pdfai {

inline void load_backends(const std::string &native_lib_dir) {
    static std::once_flag once;
    std::call_once(once, [&] {
        if (ggml_backend_reg_by_name("CPU") == nullptr) {
            ggml_backend_load_all_from_path(native_lib_dir.c_str());
        }
    });
}

// Number of fast cores: cores whose top frequency is close to the fastest one. Little cores slow
// down every step because all threads wait for the slowest.
inline int fast_core_count() {
    const long cores = sysconf(_SC_NPROCESSORS_CONF);
    long max_freq = 0;
    long freqs[64] = {};
    const long count = std::min(cores, 64L);
    for (long i = 0; i < count; i++) {
        char path[96];
        std::snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%ld/cpufreq/cpuinfo_max_freq", i);
        if (FILE *file = std::fopen(path, "r")) {
            if (std::fscanf(file, "%ld", &freqs[i]) != 1) freqs[i] = 0;
            std::fclose(file);
        }
        max_freq = std::max(max_freq, freqs[i]);
    }
    int fast = 0;
    for (long i = 0; i < count; i++) {
        if (max_freq > 0 && freqs[i] * 10 >= max_freq * 7) fast++;
    }
    if (fast == 0) fast = static_cast<int>(std::max(1L, cores - 2));
    return std::clamp(fast, 2, 8);
}

}  // namespace pdfai
