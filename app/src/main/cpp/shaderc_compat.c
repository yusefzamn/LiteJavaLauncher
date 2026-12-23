/*
 * LWJGL 3.4.3 Mojang bindings reference shaderc_compile_options_set_max_id_bound.
 *
 * The pinned Android shaderc build predates this optional setter. Upstream
 * shaderc's default max ID bound is 0x3FFFFF, so a no-op preserves the
 * implementation's default while exporting the ABI entry point LWJGL needs.
 * The original shaderc library remains a DT_NEEDED dependency of this shim;
 * all other shaderc symbols are resolved from that dependency.
 */
#include <stddef.h>
#include <stdint.h>
#include <android/log.h>

#define LITEJAVA_DEFAULT_MAX_ID_BOUND UINT32_C(0x003FFFFF)

__attribute__((visibility("default")))
void shaderc_compile_options_set_max_id_bound(void *options, uint32_t max_id_bound) {
    if (options == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, "LiteJavaShaderc",
                "LWJGL requested max ID bound with null shaderc options");
        return;
    }

    if (max_id_bound != LITEJAVA_DEFAULT_MAX_ID_BOUND) {
        __android_log_print(ANDROID_LOG_WARN, "LiteJavaShaderc",
                "Android shaderc keeps its native default max ID bound 0x%X; "
                "LWJGL requested 0x%X",
                LITEJAVA_DEFAULT_MAX_ID_BOUND, max_id_bound);
    }
}
