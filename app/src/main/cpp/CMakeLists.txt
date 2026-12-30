cmake_minimum_required(VERSION 3.22.1)
project(llamajni LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp is fetched into this directory by scripts/fetch_llama_cpp.sh.
if(NOT EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/CMakeLists.txt")
    message(FATAL_ERROR
        "llama.cpp is missing. Run scripts/fetch_llama_cpp.sh before building.")
endif()

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp build-llama)

add_library(llamajni SHARED llama-jni.cpp)

find_library(log-lib log)

target_link_libraries(llamajni llama ggml android ${log-lib})

# Optional native TTS engine (Gaurav-code7/Tts_gen) fetched by scripts/fetch_tts_engine.sh.
option(TTS_ENGINE_ENABLED "Build native TTS JNI bridge (libttsjni.so)" OFF)
set(TTS_ENGINE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/tts_engine")
set(ORT_ANDROID_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/onnxruntime-android/${ANDROID_ABI}")

if(TTS_ENGINE_ENABLED AND EXISTS "${TTS_ENGINE_DIR}/CMakeLists.txt")
    if(NOT ONNXRUNTIME_ROOT AND EXISTS "${ORT_ANDROID_ROOT}/include" AND EXISTS "${ORT_ANDROID_ROOT}/lib/libonnxruntime.so")
        set(ONNXRUNTIME_ROOT "${ORT_ANDROID_ROOT}" CACHE PATH "ONNX Runtime Android SDK root" FORCE)
    endif()

    if(ONNXRUNTIME_ROOT)
        set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
        set(TTS_BUILD_HTTP_SERVER OFF CACHE BOOL "" FORCE)
        set(TTS_ENABLE_MP3 OFF CACHE BOOL "" FORCE)
        add_subdirectory("${TTS_ENGINE_DIR}" build-tts-engine)

        add_library(ttsjni SHARED tts-jni.cpp)
        target_include_directories(ttsjni PRIVATE "${TTS_ENGINE_DIR}/include")
        target_link_libraries(ttsjni tts_engine android ${log-lib})
        message(STATUS "TTS engine enabled (libttsjni.so + libtts_engine.so)")
    else()
        message(WARNING "TTS_ENGINE_ENABLED=ON but ONNXRUNTIME_ROOT was not found for ${ANDROID_ABI}; skipping libttsjni.so")
    endif()
else()
    message(STATUS "TTS engine disabled (run scripts/fetch_tts_engine.sh and pass -PenableTtsEngine=true)")
endif()
