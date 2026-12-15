cmake_minimum_required(VERSION 3.18)
project(litejava C)
add_library(litejava SHARED jvm_bridge.c)
target_link_libraries(litejava log dl)
add_library(lwjgl SHARED lwjgl_native.c lwjgl_display_stubs.c)
target_link_libraries(lwjgl log)

# gl4es: translates OpenGL 2.x calls to OpenGL ES; builds libGL.so
set(ANDROID ON CACHE BOOL "" FORCE)
set(NOX11 ON CACHE BOOL "" FORCE)
set(USE_ANDROID_LOG ON CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/gl4es gl4es_build)
