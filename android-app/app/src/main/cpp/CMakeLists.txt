cmake_minimum_required(VERSION 3.22)
project(cartucho_engram_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(FetchContent)
FetchContent_Declare(
  llama_cpp
  GIT_REPOSITORY https://github.com/ggerganov/llama.cpp.git
  GIT_TAG master
)
FetchContent_MakeAvailable(llama_cpp)

find_library(log-lib log)
find_library(sqlite-lib sqlite3)
if(NOT sqlite-lib)
  message(FATAL_ERROR "Android NDK SQLite3 system library not found")
endif()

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
  PRIVATE llama ${sqlite-lib} ${log-lib}
)

if(ANDROID)
  target_link_options(cartucho_engram PRIVATE -Wl,-z,max-page-size=16384)
endif()
