package com.opus.engine.linux;

import android.content.Context;

import com.opus.engine.process.ExecEnvironment;

import java.io.File;

/**
 * Liga o guest Linux (proot) num ambiente de processo:
 * ELF estrangeiro glibc/musl que uma ferramenta baixar no meio
 * do build (protoc estatico, ferramenta dinamica ld-linux)
 * executa via proot em vez de morrer no linker64/kernel.
 * Quem configura e a IDE (preparacao), quem baixa e resolve
 * continua sendo o Gradle/plugin; nada por ferramenta.
 *
 * Rootfs Debian instalado = guest completo (libs dinamicas
 * do rootfs). Sem rootfs, root vazio + binds: estatico roda
 * igual, dinamico precisa do Linux instalado na preparacao.
 */
public final class GuestExec {

    /** Sem proot/loader no APK: guest nao configurado. */
    public static final int NO_PROOT = 0;
    /** Proot com root vazio: so binario estatico. */
    public static final int EMPTY_ROOT = 1;
    /** Rootfs Debian pronto: estatico e dinamico. */
    public static final int ROOTFS_READY = 2;

    private GuestExec() {}

    public static int configure(ExecEnvironment env,
            Context ctx) {
        if (env == null || ctx == null) return NO_PROOT;
        LinuxPaths paths = new LinuxPaths(ctx);
        if (!paths.prootPresent() || !paths.loaderPresent()) {
            return NO_PROOT;
        }
        paths.ensureDirs();
        boolean ready = paths.rootfsLooksInstalled();
        File root = ready ? paths.rootfs
                : new File(paths.runtime, "guest-root");
        root.mkdirs();
        env.guest(paths.proot, paths.loader, root,
                paths.tmp, paths.home);
        return ready ? ROOTFS_READY : EMPTY_ROOT;
    }
}

