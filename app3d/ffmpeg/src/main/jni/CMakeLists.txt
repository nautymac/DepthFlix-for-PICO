#
# Copyright 2021 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

cmake_minimum_required(VERSION 3.21.0 FATAL_ERROR)

# Enable C++11 features.
set(CMAKE_CXX_STANDARD 11)

project(libffmpegJNI C CXX)

set(ffmpeg_location "${CMAKE_CURRENT_SOURCE_DIR}/ffmpeg")
set(ffmpeg_binaries "${ffmpeg_location}/android-libs/${ANDROID_ABI}")

foreach(ffmpeg_lib avutil swresample avcodec)
    set(ffmpeg_lib_filename lib${ffmpeg_lib}.a)
    set(ffmpeg_lib_file_path ${ffmpeg_binaries}/${ffmpeg_lib_filename})
    add_library(
            ${ffmpeg_lib}
            STATIC
            IMPORTED)
    set_target_properties(
            ${ffmpeg_lib} PROPERTIES
            IMPORTED_LOCATION
            ${ffmpeg_lib_file_path})
endforeach()

include_directories(${ffmpeg_location})
find_library(android_log_lib log)

add_library(ffmpegJNI
            SHARED
            ffmpeg_jni.cc)

target_link_libraries(ffmpegJNI
                      PRIVATE android
                      PRIVATE swresample
                      PRIVATE avcodec
                      PRIVATE avutil
                      PRIVATE ${android_log_lib})

# Additional flags needed for "arm64-v8a" from NDK 23.1.7779620 and above.
# See https://github.com/google/ExoPlayer/issues/9933#issuecomment-1029775358.
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_link_options(ffmpegJNI PRIVATE "-Wl,-Bsymbolic")
endif()

# 16KB 페이지 크기 기기 지원 (Google Play 가 신규 앱에 요구). NDK 26 의 기본값은 4KB 라
# LOAD 세그먼트 정렬을 직접 올려야 한다 — llvm-readelf -l 로 Align 0x4000 을 확인할 것.
target_link_options(ffmpegJNI PRIVATE "-Wl,-z,max-page-size=16384")

# 애트모스(E-AC-3 JOC). 라이브러리를 만들지 않은 곳에서는 빠지고, 그러면 바탕 5.1/7.1 만 나온다.
set(openjoc_location "${CMAKE_CURRENT_SOURCE_DIR}/openjoc")
if(EXISTS "${openjoc_location}/${ANDROID_ABI}/libopenjoc_capi.a")
    add_library(openjoc STATIC IMPORTED)
    set_target_properties(openjoc PROPERTIES
            IMPORTED_LOCATION "${openjoc_location}/${ANDROID_ABI}/libopenjoc_capi.a"
            INTERFACE_INCLUDE_DIRECTORIES "${openjoc_location}")
    add_library(atmosJNI SHARED atmos_jni.cc)
    target_link_libraries(atmosJNI PRIVATE openjoc PRIVATE ${android_log_lib})
    target_link_options(atmosJNI PRIVATE
            "-Wl,--gc-sections" "-Wl,--exclude-libs,ALL" "-Wl,-z,max-page-size=16384")
endif()
