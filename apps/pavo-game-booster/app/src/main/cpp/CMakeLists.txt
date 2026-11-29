cmake_minimum_required(VERSION 3.22.1)
project(pavo_gles_layer)

add_library(GLES_pavo SHARED pavo_gles_layer.cpp)

target_compile_features(GLES_pavo PRIVATE cxx_std_17)
target_compile_options(GLES_pavo PRIVATE -Wall -Wextra -Werror=return-type -fvisibility=hidden)
target_link_libraries(GLES_pavo PRIVATE log)
