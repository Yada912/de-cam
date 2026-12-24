cmake_minimum_required(VERSION 3.22.1)
project(decam_native CXX)
add_library(decam_native SHARED framestats.cpp)
target_link_libraries(decam_native)
