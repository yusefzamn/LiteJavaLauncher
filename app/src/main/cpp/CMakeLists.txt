cmake_minimum_required(VERSION 3.18)
project(litejava C)
add_library(litejava SHARED jvm_bridge.c)
target_link_libraries(litejava log dl)
add_library(lwjgl SHARED lwjgl_native.c lwjgl_display_stubs.c)
target_link_libraries(lwjgl log)

set(ANDROID ON CACHE BOOL "" FORCE)
set(NOX11 ON CACHE BOOL "" FORCE)
set(USE_ANDROID_LOG ON CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/gl4es gl4es_build)

# Build libGL.so before lwjgl, then copy it after lwjgl is built.
# Files in src/main/jniLibs are packaged into the APK by Gradle.
add_dependencies(lwjgl GL)
set(GL_JNILIBS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/arm64-v8a)
add_custom_command(TARGET lwjgl POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E make_directory ${GL_JNILIBS_DIR}
    COMMAND ${CMAKE_COMMAND} -E copy $<TARGET_FILE:GL> ${GL_JNILIBS_DIR}/libGL.so
    VERBATIM)
