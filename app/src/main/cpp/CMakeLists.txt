cmake_minimum_required(VERSION 3.18)
project(litejava C CXX)

# ByteHook intercepts SDL3 dlsym lookups so LWJGL/RenderPearl can share
# Android's single SDL window instead of attempting a second native window.
find_package(bytehook REQUIRED CONFIG)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# GL4ES and the JNI renderer bridges are CPU hot paths; keep them optimized in debug APKs too.
add_compile_options(-O2)

add_library(litejava SHARED jvm_bridge.c crash_handler.c cxx_runtime_anchor.cpp)
target_link_libraries(litejava log dl android)

add_library(litejava_egl SHARED litejava_egl_core.c)
target_include_directories(litejava_egl PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/gl4es/include")
target_link_libraries(litejava_egl litejava log dl android EGL GLESv2)

# SDL3 EGL proxy: retry Android GLES config/context requests with vendor-compatible attributes.
add_library(litejava_sdl_egl SHARED sdl_egl_compat.c)
target_link_libraries(litejava_sdl_egl log dl EGL)

# OpenGL glue for LWJGL's nglXxx natives, generated at build time from the LWJGL jar.
set(LWJGL_JAR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/lwjgl2-src/libs/lwjgl-hybrid.jar)
set(GL_GLUE_C ${CMAKE_CURRENT_BINARY_DIR}/gl_glue.c)
add_custom_command(
    OUTPUT ${GL_GLUE_C}
    COMMAND python3 ${CMAKE_CURRENT_SOURCE_DIR}/gen_gl_glue.py ${LWJGL_JAR} ${GL_GLUE_C} ${CMAKE_CURRENT_SOURCE_DIR}/lwjgl_display_stubs.c
    DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/gen_gl_glue.py ${LWJGL_JAR} ${CMAKE_CURRENT_SOURCE_DIR}/lwjgl_display_stubs.c
    COMMENT "Generating OpenGL JNI glue from LWJGL")

add_library(lwjgl SHARED lwjgl_native.c lwjgl_display_stubs.c lwjgl_egl.c lwjgl_openal_stubs.c ${GL_GLUE_C})
# Keep LWJGL 2's native library distinct from the LWJGL 3 Android AAR's liblwjgl.so.
set_target_properties(lwjgl PROPERTIES OUTPUT_NAME "lwjgl2")
target_link_libraries(lwjgl litejava_egl log dl android EGL GLESv2)

# LWJGL 2.9.4 OpenGL ES native backend
set(LWJGL2_NATIVE_ROOT
    ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/lwjgl2-src/src/native)

target_sources(litejava PRIVATE
    ${LWJGL2_NATIVE_ROOT}/common/common_tools.c
)
target_include_directories(litejava PRIVATE
    ${LWJGL2_NATIVE_ROOT}
    ${LWJGL2_NATIVE_ROOT}/common
)

file(GLOB LWJGL2_GLES_GENERATED CONFIGURE_DEPENDS
    ${LWJGL2_NATIVE_ROOT}/generated/opengles/*.c)

file(GLOB LWJGL2_GLES_FIXED CONFIGURE_DEPENDS
    ${LWJGL2_NATIVE_ROOT}/common/opengles/*.c)

# Use the corrected JNI package symbols for the GLES callback utility.
list(FILTER LWJGL2_GLES_FIXED EXCLUDE REGEX "org_lwjgl_opengles_CallbackUtil\\.c$")

target_sources(lwjgl PRIVATE
    ${LWJGL2_NATIVE_ROOT}/linux/opengles/extgl_glx.c
    ${LWJGL2_GLES_FIXED}
    ${LWJGL2_GLES_GENERATED}
    ${CMAKE_CURRENT_SOURCE_DIR}/lwjgl_opengles_CallbackUtil.c
)

target_include_directories(lwjgl PRIVATE
    ${LWJGL2_NATIVE_ROOT}
    ${LWJGL2_NATIVE_ROOT}/common
    ${LWJGL2_NATIVE_ROOT}/common/opengles
    ${LWJGL2_NATIVE_ROOT}/generated/opengles
    ${LWJGL2_NATIVE_ROOT}/linux/opengles
)


set(ANDROID ON CACHE BOOL "" FORCE)
set(NOX11 ON CACHE BOOL "" FORCE)
set(NO_GBM ON CACHE BOOL "" FORCE)
set(DEFAULT_ES 2 CACHE STRING "" FORCE)
set(USE_ANDROID_LOG ON CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/gl4es gl4es_build)
target_compile_definitions(GL PRIVATE NOEGL)
target_link_libraries(GL dl m)
set_target_properties(GL PROPERTIES
    SUFFIX ".so"
    BUILD_WITH_INSTALL_RPATH TRUE
    INSTALL_RPATH ""
    SKIP_BUILD_RPATH TRUE
    INSTALL_RPATH_USE_LINK_PATH FALSE
)

add_dependencies(lwjgl GL)
# libglfw.so for LWJGL 3 on Android (phase 1). Append to app/src/main/cpp/CMakeLists.txt
add_library(glfw SHARED glfw_android.c)
target_link_libraries(glfw litejava log dl android EGL GLESv2)

# SDL3 Android permits one Android_Window. Reuse the first SDL_Window across
# RenderPearl's hidden GL context window and Minecraft's visible game window.
add_library(litejava_sdl_window_hook SHARED sdl_window_hook.c)
target_link_libraries(litejava_sdl_window_hook bytehook::bytehook log dl)

# LWJGL 3.4.3 Java bindings include shaderc_compile_options_set_max_id_bound,
# while the pinned Android shaderc binary predates that optional API. The
# compatibility library exports that one function and forwards all other
# shaderc symbols through its DT_NEEDED dependency.
set(LITEJAVA_SHADERC_IMPL "${CMAKE_CURRENT_SOURCE_DIR}/shaderc-link/libshaderc.so")
if(NOT EXISTS "${LITEJAVA_SHADERC_IMPL}")
    message(FATAL_ERROR "Missing pinned Android libshaderc.so for compatibility link: ${LITEJAVA_SHADERC_IMPL}")
endif()
add_library(shaderc SHARED shaderc_compat.c)
target_link_options(shaderc PRIVATE "-Wl,--no-as-needed")
target_link_libraries(shaderc PRIVATE "${LITEJAVA_SHADERC_IMPL}" log)
# Keep the wrapper basename distinct from the imported implementation file.
set_target_properties(shaderc PROPERTIES
    OUTPUT_NAME "litejava_shaderc_compat"
    BUILD_RPATH "$ORIGIN"
    INSTALL_RPATH "$ORIGIN"
)

# NG-GL4ES plus the legacy entry points LWJGL needs before it loads GL 3.3 core.
add_library(litejava_gl SHARED gl_compat_stubs.c)
target_link_options(litejava_gl PRIVATE "-Wl,--no-as-needed"
    "-L${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/arm64-v8a" "-lng_gl4es")
target_link_libraries(litejava_gl PRIVATE dl)
