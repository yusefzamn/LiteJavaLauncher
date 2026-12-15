cmake_minimum_required(VERSION 3.18)
project(litejava C)
add_library(litejava SHARED jvm_bridge.c)
target_link_libraries(litejava log dl)
add_library(lwjgl SHARED lwjgl_native.c lwjgl_display_stubs.c)
target_link_libraries(lwjgl log)

# Remember the output folder Gradle expects for packaging.
set(LITEJAVA_LIB_OUT ${CMAKE_LIBRARY_OUTPUT_DIRECTORY})

set(ANDROID ON CACHE BOOL "" FORCE)
set(NOX11 ON CACHE BOOL "" FORCE)
set(USE_ANDROID_LOG ON CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/gl4es gl4es_build)

# gl4es changes the output folder; put libGL.so back where Gradle packages from.
set_target_properties(GL PROPERTIES LIBRARY_OUTPUT_DIRECTORY ${LITEJAVA_LIB_OUT})
