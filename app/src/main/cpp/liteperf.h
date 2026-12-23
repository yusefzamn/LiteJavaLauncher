/* Low-overhead frame-time diagnostics for the SDL3/LWJGL renderer. */
#pragma once
#include <stdlib.h>
#include <time.h>
#ifdef __ANDROID__
#include <android/log.h>
#define LP_LOG(...) __android_log_print(ANDROID_LOG_INFO, "LitePerf", __VA_ARGS__)
#else
#include <stdio.h>
#define LP_LOG(...) (printf(__VA_ARGS__), putchar('\n'))
#endif

static inline int lp_frame_cmp(const void *a, const void *b) {
    float d = *(const float *)a - *(const float *)b;
    return (d > 0) - (d < 0);
}

/* Call only after a successful eglSwapBuffers, on the render thread. */
static inline void lp_frame_tick(void) {
    static float samples[300];
    static int count;
    static double previous;
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return;
    double now = ts.tv_sec * 1000.0 + ts.tv_nsec / 1000000.0;
    if (previous > 0.0 && count < 300)
        samples[count++] = (float)(now - previous);
    previous = now;
    if (count < 300) return;
    qsort(samples, 300, sizeof samples[0], lp_frame_cmp);
    LP_LOG("frame ms p50=%.1f p95=%.1f p99=%.1f max=%.1f",
           samples[150], samples[285], samples[297], samples[299]);
    count = 0;
}
