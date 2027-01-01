# libnpuwhisper.so: Whisper large-v3-turbo on the Hexagon NPU (QNN HTP) + its JNI.
# QNN itself is not linked: libQnnHtp.so / libQnnSystem.so / libcdsprpc.so are dlopen'ed
# at runtime, so only the QNN C API headers are needed (tools/fetch-qnn-headers.sh).

cmake_minimum_required(VERSION 3.22)
project(npuwhisper CXX)

add_library(npuwhisper SHARED npu_whisper.cpp whisper_mel.cpp)
target_compile_features(npuwhisper PRIVATE cxx_std_17)
# fp16 conversions use _Float16; Oryon (SM8750) has the ARMv8.2 FP16 extension.
target_compile_options(npuwhisper PRIVATE -O3 -march=armv8.2-a+fp16)
target_link_libraries(npuwhisper PRIVATE log)

if (DEFINED ENV{QNN_INCLUDE_DIR} AND EXISTS "$ENV{QNN_INCLUDE_DIR}/QnnInterface.h")
    target_include_directories(npuwhisper PRIVATE $ENV{QNN_INCLUDE_DIR})
    target_compile_definitions(npuwhisper PRIVATE WB_HAVE_QNN)
    message(STATUS "npuwhisper: QNN headers in $ENV{QNN_INCLUDE_DIR}")
else()
    message(FATAL_ERROR "npuwhisper: QNN headers not found (QNN_INCLUDE_DIR), run tools/build-apk.sh")
endif()

# libtinyasrjni.so: tinyasr on the CPU, linked from the static library of tools/fetch-tinyasr.sh.
if (NOT EXISTS "$ENV{TINYASR_DIR}/libtinyasr.a")
    message(FATAL_ERROR "tinyasrjni: libtinyasr.a not found (TINYASR_DIR), run tools/build-apk.sh")
endif()
add_library(tinyasrjni SHARED tiny_asr.cpp)
target_compile_features(tinyasrjni PRIVATE cxx_std_17)
target_include_directories(tinyasrjni PRIVATE $ENV{TINYASR_DIR})
target_link_options(tinyasrjni PRIVATE -Wl,--exclude-libs,ALL)
target_link_libraries(tinyasrjni PRIVATE $ENV{TINYASR_DIR}/libtinyasr.a log dl m)
