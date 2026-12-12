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
# GPU: llama.cpp's OpenCL backend, tuned for Adreno GPUs (Snapdragon phones). It is one more
# libggml-opencl.so loaded at run time like the CPU variants; on a phone without OpenCL it simply
# fails to load and the model runs on the CPU. The build links against the Khronos ICD loader, but
# that library is left out of the APK: the phone's own /vendor libOpenCL.so is used (declared with
# <uses-native-library> in the manifest).
option(PDFAI_OPENCL "Build the OpenCL GPU backend" OFF)
if (ANDROID_ABI STREQUAL "arm64-v8a")
    set(PDFAI_OPENCL ON)
endif ()
if (PDFAI_OPENCL)
    FetchContent_Declare(
        openclheaders
        GIT_REPOSITORY https://github.com/KhronosGroup/OpenCL-Headers.git
        GIT_TAG 657b6d0f74eff94f31e567ab1f67159b0997048a # v2026.05.29
    )
    FetchContent_Declare(
        openclicd
        GIT_REPOSITORY https://github.com/KhronosGroup/OpenCL-ICD-Loader.git
        GIT_TAG 9417a37f3b8cbf2421560724bae452d53ef01a31 # v2026.05.29
    )
    FetchContent_GetProperties(openclheaders)
    if (NOT openclheaders_POPULATED)
        FetchContent_Populate(openclheaders)
    endif ()
    set(OPENCL_ICD_LOADER_HEADERS_DIR "${openclheaders_SOURCE_DIR}" CACHE PATH "" FORCE)
    set(OPENCL_ICD_LOADER_BUILD_TESTING OFF CACHE BOOL "" FORCE)
    set(OPENCL_ICD_LOADER_BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
    set(ENABLE_OPENCL_LAYERINFO OFF CACHE BOOL "" FORCE)
    set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
    FetchContent_MakeAvailable(openclicd)
    # Point FindOpenCL (used by ggml-opencl) at these headers and the loader target.
    set(OpenCL_INCLUDE_DIR "${openclheaders_SOURCE_DIR}" CACHE PATH "" FORCE)
    set(OpenCL_LIBRARY OpenCL CACHE STRING "" FORCE)
    set(GGML_OPENCL ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_EMBED_KERNELS ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_USE_ADRENO_KERNELS ON CACHE BOOL "" FORCE)
    set(GGML_OPENCL_USE_ADRENO_BIN_KERNELS OFF CACHE BOOL "" FORCE)
    set(GGML_OPENCL_ADRENO_BIN_KERNELS_FETCH OFF CACHE BOOL "" FORCE)
endif ()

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
    set(PDFAI_ALIGNED pdfllm pdfwhisper)
    if (TARGET ggml-opencl)
        list(APPEND PDFAI_ALIGNED ggml-opencl)
    endif ()
    foreach (target ${PDFAI_ALIGNED})
        target_link_options(${target} PRIVATE "-Wl,-z,max-page-size=16384")
    endforeach ()
endif ()
