cmake_minimum_required(VERSION 3.22.1)
project(decam_native CXX)
add_library(decam_native SHARED framestats.cpp pano.cpp photo.cpp)
target_link_libraries(decam_native jnigraphics)
