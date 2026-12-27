// SPDX-License-Identifier: MIT
#include <stdio.h>
#include "core.h"

#include <fcntl.h>
#include <unistd.h>
#include <string.h>

static void __attribute__((constructor)) early_trace(void) {
    const char *p = "/storage/emulated/0/SandBoxOL/BlockMan/config/box64-early.log";
    int fd = open(p, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd >= 0) {
        const char *m = "box64 early constructor reached\n";
        write(fd, m, strlen(m));
        /* also try stderr */
        const char *m2 = "[BOX64-EARLY] constructor reached\n";
        write(2, m2, strlen(m2));
        close(fd);
    } else {
        /* fallback to app-private dir */
        const char *p2 = "/data/user/0/com.sandboxol.blockymods/files/box64-early.log";
        fd = open(p2, O_WRONLY | O_CREAT | O_TRUNC, 0644);
        if (fd >= 0) {
            const char *m = "box64 early constructor reached (private)\n";
            write(fd, m, strlen(m));
            close(fd);
        }
        const char *m2 = "[BOX64-EARLY] constructor reached (open failed for external)\n";
        write(2, m2, strlen(m2));
    }
}

int main(int argc, const char **argv, char **env) {

    setbuf(stdout, NULL);
    setbuf(stderr, NULL);
    {
        int fd = open("/storage/emulated/0/SandBoxOL/BlockMan/config/box64-early.log", O_WRONLY | O_CREAT | O_APPEND, 0644);
        if (fd >= 0) { const char *m="box64 main entered\n"; write(fd,m,strlen(m)); close(fd); }
        const char *m2="[BOX64-EARLY] main entered\n"; write(2,m2,strlen(m2));
    }

    x64emu_t* emu = NULL;
    elfheader_t* elf_header = NULL;
    if (initialize(argc, argv, env, &emu, &elf_header, 1)) {
        return -1;
    }

    return emulate(emu, elf_header);
}
