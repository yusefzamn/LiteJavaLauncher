cmake_minimum_required(VERSION 3.18)
project(litejava C)

add_library(litejava SHARED jvm_bridge.c)
target_link_libraries(litejava log dl android)

add_library(litejava_egl SHARED litejava_egl_core.c)
target_include_directories(litejava_egl PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/gl4es/include")
target_link_libraries(litejava_egl litejava log dl android EGL GLESv2)


# Independent Pojav bridge for LWJGL3 / GLFW.
# Keep the existing LWJGL2 + litejava_egl path unchanged.
set(POJAVEXEC_ROOT
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/pojavexec")

add_library(pojavexec SHARED
    ${POJAVEXEC_ROOT}/bigcoreaffinity.c
    ${POJAVEXEC_ROOT}/egl_bridge.c
    ${POJAVEXEC_ROOT}/ctxbridges/loader_dlopen.c
    ${POJAVEXEC_ROOT}/ctxbridges/gl_bridge.c
    ${POJAVEXEC_ROOT}/ctxbridges/osm_bridge.c
    ${POJAVEXEC_ROOT}/ctxbridges/egl_loader.c
    ${POJAVEXEC_ROOT}/ctxbridges/osmesa_loader.c
    ${POJAVEXEC_ROOT}/ctxbridges/swap_interval_no_egl.c
    ${POJAVEXEC_ROOT}/environ/environ.c
    ${POJAVEXEC_ROOT}/jvm_hooks/emui_iterator_fix_hook.c
    ${POJAVEXEC_ROOT}/jvm_hooks/java_exec_hooks.c
    ${POJAVEXEC_ROOT}/jvm_hooks/lwjgl_dlopen_hook.c
    ${POJAVEXEC_ROOT}/input_bridge_v3.c
    ${POJAVEXEC_ROOT}/jre_launcher.c
    ${POJAVEXEC_ROOT}/utils.c
    ${POJAVEXEC_ROOT}/stdio_is.c
    ${POJAVEXEC_ROOT}/perf_counters.c
    ${POJAVEXEC_ROOT}/lwjgl_libffi_shim.c
    ${POJAVEXEC_ROOT}/driver_helper/nsbypass.c
)

target_include_directories(pojavexec PRIVATE
    "${POJAVEXEC_ROOT}"
    "${POJAVEXEC_ROOT}/GL"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/gl4es/include"
)

target_compile_options(pojavexec PRIVATE -fvisibility=default)
target_link_options(pojavexec PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(pojavexec log dl android m)

# Ensure Android Gradle builds this native library with the launcher.
add_dependencies(litejava pojavexec)

# OpenGL glue for LWJGL's nglXxx natives, generated at build time from the LWJGL jar.
set(LWJGL_JAR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/lwjgl2-src/libs/lwjgl-hybrid.jar)
set(GL_GLUE_C ${CMAKE_CURRENT_BINARY_DIR}/gl_glue.c)
add_custom_command(
    OUTPUT ${GL_GLUE_C}
    COMMAND python3 ${CMAKE_CURRENT_SOURCE_DIR}/gen_gl_glue.py ${LWJGL_JAR} ${GL_GLUE_C} ${CMAKE_CURRENT_SOURCE_DIR}/lwjgl_display_stubs.c
    DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/gen_gl_glue.py ${LWJGL_JAR} ${CMAKE_CURRENT_SOURCE_DIR}/lwjgl_display_stubs.c
    COMMENT "Generating OpenGL JNI glue from LWJGL")

add_library(lwjgl SHARED lwjgl_native.c lwjgl_display_stubs.c lwjgl_egl.c lwjgl_openal_stubs.c ${GL_GLUE_C})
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
