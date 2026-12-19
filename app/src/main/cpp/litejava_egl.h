#ifndef LITEJAVA_EGL_H
#define LITEJAVA_EGL_H

#include <jni.h>

int litejava_egl_get_width(void);
int litejava_egl_get_height(void);
int litejava_egl_make_current(void);
void litejava_egl_release_current(void);
void litejava_egl_swap_buffers(void);
int litejava_egl_is_current(void);
void litejava_egl_destroy(void);
void litejava_egl_set_swap_interval(int interval);
const char *litejava_egl_last_error(void);

#endif
