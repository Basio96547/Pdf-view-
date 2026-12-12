# On-device engines for GGUF language models (llama.cpp) and Whisper speech recognition
# (whisper.cpp). Same layout as llama.cpp's own Android example: shared libraries, with the CPU
# code built once per instruction set (libggml-cpu-*.so) and the best one for the phone loaded at
# run time. llama.cpp and whisper.cpp share that one copy of ggml.
cmake_minimum_required(VERSION 3.22.1)
project(pdfai C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

include(FetchContent)

set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
if (ANDROID_ABI STREQUAL "arm64-v8a")
    # One CPU library per feature level (dot product, int8 matrix multiply, SVE, SME...).
    set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
    # Arm's optimised kernels for quantized models.
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
else ()
    # The x86_64 build only serves the emulator: a single generic CPU library is enough.
    set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
endif ()
set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)

# Pinned to exact commits (December 2026) so builds are reproducible. The Gradle build fetches
# them once (task fetchNativeSources) and passes FETCHCONTENT_SOURCE_DIR_*; these declarations
# are the fallback for building this directory on its own.
FetchContent_Declare(
    llama
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG e43fe3ba5c48839c749b328a44ea35cd85ce93df # b13190
    GIT_SUBMODULES ""
)
FetchContent_Declare(
    whisper
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG c331e9ca30b539cb5104150cabd654b6d6cd011c
    GIT_SUBMODULES ""
)
# llama.cpp first: whisper.cpp then reuses its ggml target instead of building its own.
FetchContent_MakeAvailable(llama)
FetchContent_MakeAvailable(whisper)

if (ANDROID)
    set(PLATFORM_LIBS android log)
else ()
    set(PLATFORM_LIBS "")
endif ()

add_library(pdfllm SHARED llm_engine.cpp llm_jni.cpp)
target_link_libraries(pdfllm PRIVATE llama llama-common ggml ggml-base ${PLATFORM_LIBS})

add_library(pdfwhisper SHARED whisper_bridge.cpp)
target_link_libraries(pdfwhisper PRIVATE whisper ggml ggml-base ${PLATFORM_LIBS})

if (ANDROID)
    # 16 KB page alignment, required on newer Android versions.
    foreach (target pdfllm pdfwhisper)
        target_link_options(${target} PRIVATE "-Wl,-z,max-page-size=16384")
    endforeach ()
endif ()
