cmake_minimum_required(VERSION 3.22)
project(cartucho_engram_native LANGUAGES CXX C)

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

# llama.cpp GGUF runtime binding is intentionally excluded from the first APK build.
# It is an integration step separate from the portable Engram reader and Kotlin UI.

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
)

target_link_libraries(cartucho_engram
  PRIVATE sqlite3 ${log-lib}
)

if(ANDROID)
  target_link_options(cartucho_engram PRIVATE -Wl,-z,max-page-size=16384)
endif()
