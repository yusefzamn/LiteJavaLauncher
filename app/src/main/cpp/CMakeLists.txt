cmake_minimum_required(VERSION 3.18)
project(litejava C)
add_library(litejava SHARED jvm_bridge.c)
target_link_libraries(litejava log dl)
