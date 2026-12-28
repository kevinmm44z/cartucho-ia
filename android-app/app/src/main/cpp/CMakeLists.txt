cmake_minimum_required(VERSION 3.22)
project(cartucho_engram_native LANGUAGES CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)
endif()

include(FetchContent)

FetchContent_Declare(
  sqlite_amalgamation
  URL https://www.sqlite.org/2025/sqlite-amalgamation-3490100.zip
)
FetchContent_MakeAvailable(sqlite_amalgamation)

add_library(sqlite3 STATIC ${sqlite_amalgamation_SOURCE_DIR}/sqlite3.c)
target_include_directories(sqlite3 PUBLIC ${sqlite_amalgamation_SOURCE_DIR})

set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "armeabi-v7a")
  set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
endif()

FetchContent_Declare(
  llama_cpp
  URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/v1.1.1.tar.gz
)
FetchContent_MakeAvailable(llama_cpp)

find_library(log-lib log)
# Android exposes sqlite3 as a platform system library. Do not use find_package,
# which is unavailable in the NDK cross-compilation sysroot.

add_library(cartucho_engram SHARED
  engram_reader.cpp
  engram_builder.cpp
  llama_engine.cpp
  jni_bridge.cpp
)

target_include_directories(cartucho_engram PRIVATE
  ${CMAKE_CURRENT_SOURCE_DIR}
  ${llama_cpp_SOURCE_DIR}/include
  ${llama_cpp_SOURCE_DIR}/ggml/include
)

if(TARGET ggml)
  set(ggml_target ggml)
elseif(TARGET ggml-base)
  set(ggml_target ggml-base)
else()
  set(ggml_target)
endif()

target_link_libraries(cartucho_engram
  PRIVATE llama sqlite3 ${ggml_target} ${log-lib}
)

if(ANDROID)
  target_link_options(cartucho_engram PRIVATE -Wl,-z,max-page-size=16384)
endif()
