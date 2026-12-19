/*
 * Native crash reporter for liblitejava.
 *
 * On a fatal signal it appends a backtrace to the game session log, then passes
 * the signal to the handler that was installed before it (the JVM's own handler
 * for implicit null checks, or the default one). So behaviour is unchanged,
 * except that the crash is written to the log first.
 *
 * Lines look like:
 *   [NATIVE] fatal signal 11 (SIGSEGV) tid=30975 fault_addr=0x0
 *     #0 pc 0x114a4  libpojavexec.so +0x114a4 Java_org_...
 * To name the code, use the unstripped .so with: addr2line -e <lib.so> <offset>
 */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <string.h>
#include <sys/syscall.h>
#include <unistd.h>
#include <unwind.h>
#include <ucontext.h>
#include "crash_handler.h"

#define MAX_FRAMES 48
#define MAX_REPORTS 20

static const int k_signals[] = { SIGSEGV, SIGBUS, SIGABRT, SIGFPE, SIGILL };
#define WATCHED ((int)(sizeof k_signals / sizeof k_signals[0]))

static char g_path[512];
static struct sigaction g_old[WATCHED];
static volatile int g_reports = 0;
static volatile sig_atomic_t g_in_handler = 0;

static int index_of(int sig) {
    for (int i = 0; i < WATCHED; i++)
        if (k_signals[i] == sig) return i;
    return -1;
}

static const char *signal_name(int sig) {
    switch (sig) {
        case SIGSEGV: return "SIGSEGV";
        case SIGBUS:  return "SIGBUS";
        case SIGABRT: return "SIGABRT";
        case SIGFPE:  return "SIGFPE";
        case SIGILL:  return "SIGILL";
        default:      return "SIG?";
    }
}

static void put(int fd, const char *s) {
    write(fd, s, strlen(s));
}

static void put_dec(int fd, long v) {
    char b[24];
    int i = (int)sizeof b;
    int neg = v < 0;
    unsigned long u = neg ? 0UL - (unsigned long)v : (unsigned long)v;
    do {
        b[--i] = (char)('0' + (u % 10));
        u /= 10;
    } while (u && i > 1);
    if (neg && i > 1) b[--i] = '-';
    write(fd, b + i, sizeof b - (size_t)i);
}

static void put_hex(int fd, uintptr_t v) {
    char b[2 + sizeof(uintptr_t) * 2];
    int i = (int)sizeof b;
    do {
        b[--i] = "0123456789abcdef"[v & 15];
        v >>= 4;
    } while (v && i > 2);
    b[--i] = 'x';
    b[--i] = '0';
    write(fd, b + i, sizeof b - (size_t)i);
}

typedef struct {
    void **pcs;
    int n;
    int max;
} bt_state;

#if !defined(__aarch64__)
static _Unwind_Reason_Code bt_cb(struct _Unwind_Context *ctx, void *arg) {
    bt_state *st = (bt_state *)arg;
    uintptr_t ip = (uintptr_t)_Unwind_GetIP(ctx);
    if (ip != 0 && st->n < st->max) st->pcs[st->n++] = (void *)ip;
    return st->n >= st->max ? _URC_END_OF_STACK : _URC_NO_REASON;
}
#endif

/* Collects frames without the unwinder when possible: _Unwind_Backtrace faults inside a signal frame. */
static int collect_frames(void *uctx, void **pcs, int max) {
#if defined(__aarch64__)
    ucontext_t *uc = (ucontext_t *)uctx;
    int n = 0;
    if (uc == NULL) return 0;
    uintptr_t pc = (uintptr_t)uc->uc_mcontext.pc;
    uintptr_t lr = (uintptr_t)uc->uc_mcontext.regs[30];
    uintptr_t fp = (uintptr_t)uc->uc_mcontext.regs[29];
    if (pc && n < max) pcs[n++] = (void *)pc;
    if (lr && n < max) pcs[n++] = (void *)lr;
    while (n < max && fp != 0 && (fp & 15) == 0) {
        uintptr_t *frame = (uintptr_t *)fp;
        uintptr_t next = frame[0];
        uintptr_t ret = frame[1];
        if (ret == 0) break;
        pcs[n++] = (void *)ret;
        if (next <= fp || next - fp > (1u << 20)) break;
        fp = next;
    }
    return n;
#else
    (void)uctx;
    bt_state st = { pcs, 0, max };
    _Unwind_Backtrace(bt_cb, &st);
    return st.n;
#endif
}

/* Diagnostic: reads the JNI caches that libpojavexec keeps in its environ struct.
 * Layout from disassembly: base+0x19c28 -> &pojav_environ; *(pojav_environ)+0x271a0 = cached jclass,
 * +0x27190 = cached jmethodID, +0x271e8 = recorded game JavaVM. */
static void print_pojav_state(int fd) {
    void *h = dlopen("libpojavexec.so", RTLD_NOW | RTLD_NOLOAD);
    if (h == NULL) { put(fd, "[NATIVE] pojav: library not loaded\n"); return; }
    void *sym = dlsym(h, "Java_org_lwjgl_glfw_CallbackBridge_nativeGetAndroidDPI");
    Dl_info di;
    memset(&di, 0, sizeof di);
    if (sym == NULL || !dladdr(sym, &di) || di.dli_fbase == NULL) { put(fd, "[NATIVE] pojav: symbol not found\n"); return; }
    uintptr_t base = (uintptr_t)di.dli_fbase;
    uintptr_t var = *(uintptr_t *)(base + 0x19c28);
    if (var == 0) { put(fd, "[NATIVE] pojav: environ variable address is NULL\n"); return; }
    uintptr_t env = *(uintptr_t *)var;
    put(fd, "[NATIVE] pojav: environ="); put_hex(fd, env);
    if (env == 0) { put(fd, "\n"); return; }
    put(fd, " class="); put_hex(fd, *(uintptr_t *)(env + 0x271a0));
    put(fd, " method="); put_hex(fd, *(uintptr_t *)(env + 0x27190));
    put(fd, " gameJvm="); put_hex(fd, *(uintptr_t *)(env + 0x271e8));
    put(fd, "\n");
}

static void print_frame(int fd, int n, uintptr_t pc) {
    Dl_info di;
    memset(&di, 0, sizeof di);
    put(fd, "  #");
    put_dec(fd, n);
    put(fd, " pc ");
    put_hex(fd, pc);
    if (dladdr((void *)pc, &di) && di.dli_fname) {
        const char *base = di.dli_fname;
        const char *slash = strrchr(base, '/');
        if (slash) base = slash + 1;
        put(fd, "  ");
        put(fd, base);
        put(fd, " +");
        put_hex(fd, pc - (uintptr_t)di.dli_fbase);
        if (di.dli_sname) {
            put(fd, " ");
            put(fd, di.dli_sname);
        }
    }
    put(fd, "\n");
}

static void crash_handler(int sig, siginfo_t *info, void *uctx) {
    /* Re-entered through the chained handler (libsigchain can call us back): stop here.
     * Restoring the default action makes the faulting instruction kill the process. */
    if (g_in_handler) {
        signal(sig, SIG_DFL);
        return;
    }
    g_in_handler = 1;
    if (g_path[0] != 0 && g_reports < MAX_REPORTS) {
        g_reports++;
        int fd = open(g_path, O_WRONLY | O_CREAT | O_APPEND, 0644);
        if (fd >= 0) {
            void *pcs[MAX_FRAMES];
            put(fd, "[NATIVE] fatal signal ");
            put_dec(fd, sig);
            put(fd, " (");
            put(fd, signal_name(sig));
            put(fd, ") tid=");
            put_dec(fd, (long)syscall(SYS_gettid));
            put(fd, " fault_addr=");
            put_hex(fd, (uintptr_t)(info ? info->si_addr : NULL));
            put(fd, "\n");
            int nframes = collect_frames(uctx, pcs, MAX_FRAMES);
            for (int i = 0; i < nframes; i++) print_frame(fd, i, (uintptr_t)pcs[i]);
            print_pojav_state(fd);
            put(fd, "[NATIVE] end\n");
            close(fd);
        }
    }

    int idx = index_of(sig);
    struct sigaction *old = idx >= 0 ? &g_old[idx] : NULL;
    if (old != NULL && (old->sa_flags & SA_SIGINFO) && old->sa_sigaction) {
        old->sa_sigaction(sig, info, uctx);
        g_in_handler = 0;
        return;
    }
    if (old != NULL && !(old->sa_flags & SA_SIGINFO) && old->sa_handler != SIG_DFL
        && old->sa_handler != SIG_IGN && old->sa_handler != NULL) {
        old->sa_handler(sig);
        g_in_handler = 0;
        return;
    }
    /* No previous handler: returning re-runs the faulting instruction, which then kills the process. */
    g_in_handler = 0;
    signal(sig, SIG_DFL);
}

void litejava_crash_set_path(const char *path) {
    if (path == NULL) {
        g_path[0] = 0;
        return;
    }
    strncpy(g_path, path, sizeof g_path - 1);
    g_path[sizeof g_path - 1] = 0;
}

void litejava_crash_install(void) {
    for (int i = 0; i < WATCHED; i++) {
        struct sigaction cur;
        memset(&cur, 0, sizeof cur);
        if (sigaction(k_signals[i], NULL, &cur) != 0) continue;
        if ((cur.sa_flags & SA_SIGINFO) && cur.sa_sigaction == crash_handler) continue;

        struct sigaction sa;
        memset(&sa, 0, sizeof sa);
        sa.sa_sigaction = crash_handler;
        sa.sa_flags = SA_SIGINFO;
        sigemptyset(&sa.sa_mask);
        sigaction(k_signals[i], &sa, &g_old[i]);
    }
}

#ifndef LITEJAVA_HOST_TEST
#include <jni.h>

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_installCrashLog(JNIEnv *env, jclass cls, jstring path) {
    (void)cls;
    if (path == NULL) return;
    const char *s = (*env)->GetStringUTFChars(env, path, NULL);
    if (s == NULL) return;
    litejava_crash_set_path(s);
    (*env)->ReleaseStringUTFChars(env, path, s);
    litejava_crash_install();
}
#endif
