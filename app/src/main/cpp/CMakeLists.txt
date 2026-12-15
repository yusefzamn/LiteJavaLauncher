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

# gl4es writes libGL.so to its own folder, which Gradle does not package.
# Copy it into src/main/jniLibs, which Gradle packages automatically.
set(GL_JNILIBS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/arm64-v8a)
file(MAKE_DIRECTORY ${GL_JNILIBS_DIR})
add_custom_target(copy_libgl ALL
    COMMAND ${CMAKE_COMMAND} -E copy $<TARGET_FILE:GL> ${GL_JNILIBS_DIR}/libGL.so
    DEPENDS GL
    COMMENT "Copying libGL.so into jniLibs")
