cmake_minimum_required(VERSION 3.18)
project(litejava C)

add_library(litejava SHARED jvm_bridge.c)
target_link_libraries(litejava log dl android)

# OpenGL glue for LWJGL's nglXxx natives, generated at build time from the LWJGL jar.
set(LWJGL_JAR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/lwjgl/lwjgl-2.9.4.jar)
set(GL_GLUE_C ${CMAKE_CURRENT_BINARY_DIR}/gl_glue.c)
add_custom_command(
    OUTPUT ${GL_GLUE_C}
    COMMAND python3 ${CMAKE_CURRENT_SOURCE_DIR}/gen_gl_glue.py ${LWJGL_JAR} ${GL_GLUE_C} ${CMAKE_CURRENT_SOURCE_DIR}/lwjgl_display_stubs.c
    DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/gen_gl_glue.py ${LWJGL_JAR} ${CMAKE_CURRENT_SOURCE_DIR}/lwjgl_display_stubs.c
    COMMENT "Generating OpenGL JNI glue from LWJGL")

add_library(lwjgl SHARED lwjgl_native.c lwjgl_display_stubs.c lwjgl_egl.c lwjgl_openal_stubs.c ${GL_GLUE_C})
target_link_libraries(lwjgl log dl android EGL GLESv2)

set(ANDROID ON CACHE BOOL "" FORCE)
set(NOX11 ON CACHE BOOL "" FORCE)
set(USE_ANDROID_LOG ON CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/gl4es gl4es_build)

add_dependencies(lwjgl GL)

set(GL_JNILIBS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/arm64-v8a)

add_custom_command(TARGET lwjgl POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E make_directory ${GL_JNILIBS_DIR}
    COMMAND ${CMAKE_COMMAND} -E copy $<TARGET_FILE:GL> ${GL_JNILIBS_DIR}/libGL.so
    VERBATIM)
