/*
 * No-op legacy GL 3.3 packed-vertex entry points that NG-GL4ES does not export.
 * LWJGL loads these first and, if any is missing, skips the whole GL 3.3 core
 * group (glVertexAttribDivisor, samplers, ...). Minecraft never calls them.
 * This library also links to libng_gl4es.so, so all real GL symbols resolve
 * through it.
 */
#define STUB(name) __attribute__((visibility("default"))) void name(void) {}

STUB(glTexCoordP1ui)
STUB(glTexCoordP2ui)
STUB(glTexCoordP3ui)
STUB(glTexCoordP4ui)
STUB(glTexCoordP1uiv)
STUB(glTexCoordP2uiv)
STUB(glTexCoordP3uiv)
STUB(glTexCoordP4uiv)
STUB(glMultiTexCoordP1ui)
STUB(glMultiTexCoordP2ui)
STUB(glMultiTexCoordP3ui)
STUB(glMultiTexCoordP4ui)
STUB(glMultiTexCoordP1uiv)
STUB(glMultiTexCoordP2uiv)
STUB(glMultiTexCoordP3uiv)
STUB(glMultiTexCoordP4uiv)
STUB(glNormalP3ui)
STUB(glNormalP3uiv)
STUB(glColorP3ui)
STUB(glColorP4ui)
STUB(glColorP3uiv)
STUB(glColorP4uiv)
STUB(glSecondaryColorP3ui)
STUB(glSecondaryColorP3uiv)

/*
 * Texture upload diagnostics. Minecraft resolves GL through this library first,
 * so these wrappers see every sub-image upload. They log any GL error raised
 * before or by the upload and consume it, so the game keeps running.
 */
#include <dlfcn.h>
#include <stdint.h>
#include <stdio.h>

#define EXPORT __attribute__((visibility("default")))

typedef unsigned int (*get_error_fn)(void);
typedef void (*get_integerv_fn)(unsigned int, int *);
typedef void (*sub_image_2d_fn)(unsigned int, int, int, int, int, int,
                                unsigned int, unsigned int, const void *);
typedef void (*sub_image_3d_fn)(unsigned int, int, int, int, int, int, int, int,
                                unsigned int, unsigned int, const void *);

static void *gl4es_symbol(const char *name) {
    static void *handle = NULL;
    if (handle == NULL) handle = dlopen("libng_gl4es.so", RTLD_NOW);
    return handle != NULL ? dlsym(handle, name) : NULL;
}

/* Returns the first pending GL error and clears the rest. */
static unsigned int take_errors(void) {
    static get_error_fn get_error = NULL;
    if (get_error == NULL) get_error = (get_error_fn) gl4es_symbol("glGetError");
    unsigned int first = 0;
    for (int i = 0; get_error != NULL && i < 16; i++) {
        unsigned int error = get_error();
        if (error == 0) break;
        if (first == 0) first = error;
    }
    return first;
}

static int gl_int(unsigned int name) {
    static get_integerv_fn get_integerv = NULL;
    if (get_integerv == NULL) get_integerv = (get_integerv_fn) gl4es_symbol("glGetIntegerv");
    int value = -1;
    if (get_integerv != NULL) get_integerv(name, &value);
    return value;
}

static void report_upload(const char *call, unsigned int before, unsigned int after,
                          unsigned int target, int level, int x, int y, int z,
                          int width, int height, unsigned int format, unsigned int type) {
    static int reports = 0;
    if ((before == 0 && after == 0) || reports >= 20) return;
    reports++;
    fprintf(stderr, "[LiteJava-GL] %s before=0x%x after=0x%x target=0x%x level=%d "
            "offset=%d,%d,%d size=%dx%d format=0x%x type=0x%x "
            "pbo=%d rowLength=%d skip=%d,%d\n",
            call, before, after, target, level, x, y, z, width, height, format, type,
            gl_int(0x88EF), gl_int(0x0CF2), gl_int(0x0CF4), gl_int(0x0CF3));
    fflush(stderr);
    take_errors(); /* the queries above must not leave errors behind */
}

typedef void (*bind_buffer_fn)(unsigned int, unsigned int);
typedef void (*buffer_param_fn)(unsigned int, unsigned int, int *);
typedef void *(*map_range_fn)(unsigned int, intptr_t, intptr_t, unsigned int);
typedef unsigned char (*unmap_fn)(unsigned int);

/*
 * NG-GL4ES rejects animated-texture uploads that read from a pixel unpack
 * buffer (GL_INVALID_OPERATION). A rejected call changes nothing, so redo it
 * from the mapped buffer as a normal client-memory upload. RGBA8 only.
 */
static void retry_without_pbo(sub_image_2d_fn upload, unsigned int target, int level,
                              int x, int y, int width, int height,
                              unsigned int format, unsigned int type, const void *pixels) {
    static int reports = 0;
    int pbo = gl_int(0x88EF);                 /* PIXEL_UNPACK_BUFFER_BINDING */
    if (pbo <= 0 || format != 0x1908 || type != 0x1401) return;

    bind_buffer_fn bind = (bind_buffer_fn) gl4es_symbol("glBindBuffer");
    buffer_param_fn parameter = (buffer_param_fn) gl4es_symbol("glGetBufferParameteriv");
    map_range_fn map = (map_range_fn) gl4es_symbol("glMapBufferRange");
    unmap_fn unmap = (unmap_fn) gl4es_symbol("glUnmapBuffer");
    if (!bind || !parameter || !map || !unmap) return;

    int size = 0, mapped = 0;
    parameter(0x88EC, 0x8764, &size);         /* BUFFER_SIZE */
    parameter(0x88EC, 0x88BC, &mapped);       /* BUFFER_MAPPED */
    int row = gl_int(0x0CF2), skip_x = gl_int(0x0CF4), skip_y = gl_int(0x0CF3);
    if (row <= 0) row = width;
    if (skip_x < 0) skip_x = 0;
    if (skip_y < 0) skip_y = 0;
    long long offset = (long long) (uintptr_t) pixels;
    long long needed = ((long long) (skip_y + height - 1) * row + skip_x + width) * 4;
    take_errors();

    unsigned int result = 0xFFFF;             /* not attempted */
    if (!mapped && width > 0 && height > 0 && offset + needed <= size) {
        const char *data = (const char *) map(0x88EC, 0, size, 0x0001 /* READ */);
        if (data != NULL) {
            bind(0x88EC, 0);
            upload(target, level, x, y, width, height, format, type, data + offset);
            result = take_errors();
            bind(0x88EC, (unsigned int) pbo);
            unmap(0x88EC);
        }
        take_errors();
    }
    if (reports < 20) {
        reports++;
        fprintf(stderr, "[LiteJava-GL] retry without PBO: result=0x%x size=%d mapped=%d "
                "offset=%lld needed=%lld\n", result, size, mapped, offset, needed);
        fflush(stderr);
    }
}

EXPORT void glTexSubImage2D(unsigned int target, int level, int x, int y,
                            int width, int height, unsigned int format,
                            unsigned int type, const void *pixels) {
    static sub_image_2d_fn real = NULL;
    if (real == NULL) real = (sub_image_2d_fn) gl4es_symbol("glTexSubImage2D");
    if (real == NULL) return;
    unsigned int before = take_errors();
    real(target, level, x, y, width, height, format, type, pixels);
    unsigned int after = take_errors();
    report_upload("glTexSubImage2D", before, after, target, level, x, y, 0,
                  width, height, format, type);
    if (after != 0) {
        retry_without_pbo(real, target, level, x, y, width, height, format, type, pixels);
    }
}

EXPORT void glTexSubImage3D(unsigned int target, int level, int x, int y, int z,
                            int width, int height, int depth, unsigned int format,
                            unsigned int type, const void *pixels) {
    static sub_image_3d_fn real = NULL;
    if (real == NULL) real = (sub_image_3d_fn) gl4es_symbol("glTexSubImage3D");
    if (real == NULL) return;
    unsigned int before = take_errors();
    real(target, level, x, y, z, width, height, depth, format, type, pixels);
    unsigned int after = take_errors();
    report_upload("glTexSubImage3D", before, after, target, level, x, y, z,
                  width, height, format, type);
}
