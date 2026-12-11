cmake_minimum_required(VERSION 3.31.6)
project(llama)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../../third_party/llama.cpp llama.cpp-build)

add_library(llama SHARED src/main/cpp/llama-android.cpp)

target_link_libraries(llama
    llama
    android
    log
)
