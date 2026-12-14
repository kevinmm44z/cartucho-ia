cmake_minimum_required(VERSION 3.22)
project(cartucho_engram_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(FetchContent)

FetchContent_Declare(
  sqlite_amalgamation
  URL https://www.sqlite.org/2025/sqlite-amalgamation-3490100.zip
)
FetchContent_MakeAvailable(sqlite_amalgamation)

add_library(sqlite3 STATIC ${sqlite_amalgamation_SOURCE_DIR}/sqlite3.c)
target_include_directories(sqlite3 PUBLIC ${sqlite_amalgamation_SOURCE_DIR})

FetchContent_Declare(
  llama_cpp
  GIT_REPOSITORY https://github.com/ggerganov/llama.cpp.git
  GIT_TAG master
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
)

target_link_libraries(cartucho_engram
  PRIVATE llama sqlite3 ${log-lib}
)

if(ANDROID)
  target_link_options(cartucho_engram PRIVATE -Wl,-z,max-page-size=16384)
endif()
