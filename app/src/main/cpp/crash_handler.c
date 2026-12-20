/*
 * Native crash reporter for liblitejava.
 *
 * Records watched signals before chaining them to the previous runtime handler.
 * HotSpot and ART deliberately use SIGSEGV for implicit null checks and guard-page
 * faults, so a logged signal is not necessarily a process crash. A returning
 * previous handler means the runtime handled or deferred that signal.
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
static int g_reports = 0;
/* Signal handlers may run concurrently on different game/JVM threads. Keep the
 * recursion guard thread-local so one thread cannot mistake another thread's
 * normal HotSpot SIGSEGV for a recursive fault and reset the process handler. */
static __thread volatile sig_atomic_t g_in_handler = 0;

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

/* Signal-context diagnostics must not walk arbitrary frame pointers or call
 * dladdr(): either can fault or take loader locks while handling SIGSEGV.
 * Record only the PC and LR supplied by the kernel. Android's crash reporter
 * can provide the full native backtrace for the original fault.
 */
static int collect_frames(void *uctx, void **pcs, int max) {
#if defined(__aarch64__)
    ucontext_t *uc = (ucontext_t *)uctx;
    int n = 0;
    if (uc == NULL || max <= 0) return 0;
    uintptr_t pc = (uintptr_t)uc->uc_mcontext.pc;
    uintptr_t lr = (uintptr_t)uc->uc_mcontext.regs[30];
    if (pc) pcs[n++] = (void *)pc;
    if (lr && n < max) pcs[n++] = (void *)lr;
    return n;
#else
    (void)uctx;
    (void)pcs;
    (void)max;
    return 0;
#endif
}

static void print_frame(int fd, int n, uintptr_t pc) {
    put(fd, "  #");
    put_dec(fd, n);
    put(fd, " pc ");
    put_hex(fd, pc);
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
    int fd = -1;
    if (g_path[0] != 0) {
        int report_number = __atomic_fetch_add(&g_reports, 1, __ATOMIC_RELAXED);
        if (report_number < MAX_REPORTS) {
            fd = open(g_path, O_WRONLY | O_CREAT | O_APPEND, 0644);
            if (fd >= 0) {
                void *pcs[MAX_FRAMES];
                put(fd, "[NATIVE] observed signal ");
                put_dec(fd, sig);
                put(fd, " (");
                put(fd, signal_name(sig));
                put(fd, ") tid=");
                put_dec(fd, (long)syscall(SYS_gettid));
                put(fd, " fault_addr=");
                put_hex(fd, (uintptr_t)(info ? info->si_addr : NULL));
                put(fd, " forwarding to previous handler\n");
                int nframes = collect_frames(uctx, pcs, MAX_FRAMES);
                for (int i = 0; i < nframes; i++) print_frame(fd, i, (uintptr_t)pcs[i]);
            }
        }
    }

    int idx = index_of(sig);
    struct sigaction *old = idx >= 0 ? &g_old[idx] : NULL;
    if (old != NULL && (old->sa_flags & SA_SIGINFO) && old->sa_sigaction) {
        old->sa_sigaction(sig, info, uctx);
        if (fd >= 0) {
            put(fd, "[NATIVE] previous handler returned; signal was handled or deferred\n");
            close(fd);
        }
        g_in_handler = 0;
        return;
    }
    if (old != NULL && !(old->sa_flags & SA_SIGINFO) && old->sa_handler != SIG_DFL
        && old->sa_handler != SIG_IGN && old->sa_handler != NULL) {
        old->sa_handler(sig);
        if (fd >= 0) {
            put(fd, "[NATIVE] previous handler returned; signal was handled or deferred\n");
            close(fd);
        }
        g_in_handler = 0;
        return;
    }
    if (fd >= 0) {
        put(fd, "[NATIVE] no previous handler; restoring default action\n");
        close(fd);
    }
    /* With no previous handler, restore the default action so the fault terminates normally. */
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

/* Capture process mappings at a safe point, outside the signal handler.
 * The absolute PC/LR values in a later crash report can then be mapped to the
 * owning shared object and its load range without calling dladdr() in a signal.
 */
void litejava_crash_dump_maps(const char *label) {
    if (g_path[0] == 0) return;
    int maps = open("/proc/self/maps", O_RDONLY);
    if (maps < 0) return;
    int out = open(g_path, O_WRONLY | O_CREAT | O_APPEND, 0644);
    if (out < 0) { close(maps); return; }

    put(out, "\n[NATIVE] maps begin: ");
    put(out, label != NULL ? label : "checkpoint");
    put(out, "\\n");
    char buffer[8192];
    size_t total = 0;
    const size_t limit = 512 * 1024;
    ssize_t n;
    while (total < limit && (n = read(maps, buffer,
            (limit - total) < sizeof(buffer) ? (size_t)(limit - total) : sizeof(buffer))) > 0) {
        ssize_t offset = 0;
        while (offset < n) {
            ssize_t written = write(out, buffer + offset, (size_t)(n - offset));
            if (written <= 0) break;
            offset += written;
        }
        total += (size_t)offset;
        if (offset < n) break;
    }
    put(out, "[NATIVE] maps end\n");
    close(out);
    close(maps);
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
