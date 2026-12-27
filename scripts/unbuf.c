#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <signal.h>
#include <unwind.h>
#include <dlfcn.h>
#include <android/log.h>

static void write_marker(const char *msg) {
    int fd = open("/storage/emulated/0/SandBoxOL/BlockMan/config/unbuf-loaded.log",
                  O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd >= 0) { write(fd, msg, strlen(msg)); close(fd); }
    fd = open("/data/user/0/com.sandboxol.blockymods/files/unbuf-loaded.log",
              O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd >= 0) { write(fd, msg, strlen(msg)); close(fd); }
    __android_log_print(ANDROID_LOG_ERROR, "UNBUF", "%s", msg);
}

/* _Unwind_Backtrace based frame collection */
struct frame_ctx { void **frames; int count; int max; };
static _Unwind_Reason_Code unwind_cb(struct _Unwind_Context *uctx, void *arg) {
    struct frame_ctx *fc = (struct frame_ctx *)arg;
    if (fc->count >= fc->max) return _URC_END_OF_STACK;
    void *ip = (void *)_Unwind_GetIP(uctx);
    if (ip) { fc->frames[fc->count++] = ip; }
    return _URC_NO_REASON;
}

static void print_backtrace(int fd) {
    void *frames[64];
    struct frame_ctx fc = { frames, 0, 64 };
    _Unwind_Backtrace(unwind_cb, &fc);
    /* print IPs, resolve via dladdr */
    for (int i = 0; i < fc.count; i++) {
        Dl_info info;
        char line[512];
        int n;
        if (dladdr(frames[i], &info) && info.dli_sname) {
            n = snprintf(line, sizeof(line), "#%02d %p %s+%p (%s)\n", i, frames[i],
                         info.dli_sname,
                         (void *)((char *)frames[i] - (char *)info.dli_saddr),
                         info.dli_fname ? info.dli_fname : "?");
        } else {
            n = snprintf(line, sizeof(line), "#%02d %p\n", i, frames[i]);
        }
        write(2, line, n);
        if (fd >= 0) write(fd, line, n);
    }
}

static void crash_handler(int sig, siginfo_t *info, void *ctx) {
    char buf[256];
    int n = snprintf(buf, sizeof(buf),
                     "\n=== CRASH signal %d addr=%p ===\n", sig, info ? info->si_addr : (void*)0);
    write(2, buf, n);
    int fd = open("/storage/emulated/0/SandBoxOL/BlockMan/config/box64-crash.log",
                  O_WRONLY | O_CREAT | O_APPEND, 0644);
    if (fd < 0) fd = open("/data/user/0/com.sandboxol.blockymods/files/box64-crash.log",
                          O_WRONLY | O_CREAT | O_APPEND, 0644);
    if (fd >= 0) { write(fd, buf, n); }
    print_backtrace(fd);
    if (fd >= 0) {
        const char *h = "\n--- /proc/self/maps ---\n";
        write(fd, h, strlen(h));
        int mfd = open("/proc/self/maps", O_RDONLY);
        if (mfd >= 0) {
            char mbuf[4096]; ssize_t r;
            while ((r = read(mfd, mbuf, sizeof(mbuf))) > 0) write(fd, mbuf, r);
            close(mfd);
        }
        close(fd);
    }
    signal(sig, SIG_DFL);
    raise(sig);
}

__attribute__((constructor)) static void unbuf_init(void) {
    setbuf(stdout, NULL);
    setbuf(stderr, NULL);
    write_marker("libunbuf constructor reached\n");
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_sigaction = crash_handler;
    sa.sa_flags = SA_SIGINFO | SA_RESTART;
    sigemptyset(&sa.sa_mask);
    sigaction(SIGSEGV, &sa, NULL);
    sigaction(SIGABRT, &sa, NULL);
    sigaction(SIGILL,  &sa, NULL);
    sigaction(SIGFPE,  &sa, NULL);
    sigaction(SIGBUS,  &sa, NULL);
}
