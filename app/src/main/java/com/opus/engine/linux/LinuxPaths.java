package com.opus.engine.linux;

import android.content.Context;

import java.io.File;

/**
 * Layout do Console Linux dentro da pasta privada do app:
 *
 *   files/linux/
 *     runtime/          marcador de instalacao e estado
 *     rootfs/debian/    sistema Debian extraido (guest /)
 *     packages/         rootfs.tar.gz baixado (+ .part)
 *     cache/            cache do apt (bind /var/cache/apt/archives)
 *     config/           resolv.conf e configuracao do host
 *     tmp/              guest /tmp e PROOT_TMP_DIR
 *     home/             guest /root (HOME)
 *
 * O proot e o loader NAO moram aqui: sao bibliotecas do APK
 * (libproot.so / libproot-loader.so no nativeLibraryDir, etapa
 * nativa), unico lugar de onde o Android deixa executar binario
 * empacotado. Aqui so resolvemos os caminhos.
 */
public final class LinuxPaths {

    public final File base;
    public final File runtime;
    public final File rootfsParent;
    public final File rootfs;
    public final File rootfsStaging;
    public final File packages;
    public final File cache;
    public final File config;
    public final File tmp;
    public final File home;
    public final File nativeLibDir;
    public final File proot;
    public final File loader;
    public final File tarball;
    public final File tarballPart;
    public final File marker;
    public final File errorFile;
    public final File resolvConf;

    public LinuxPaths(Context ctx) {
        this(ctx.getFilesDir(),
                new File(ctx.getApplicationInfo().nativeLibraryDir));
    }

    /** Construtor sem Android (fixture desktop / testes). */
    public LinuxPaths(File filesDir, File nativeLibDir) {
        this.base = new File(filesDir, "linux");
        this.runtime = new File(base, "runtime");
        this.rootfsParent = new File(base, "rootfs");
        this.rootfs = new File(rootfsParent, "debian");
        this.rootfsStaging = new File(rootfsParent, "debian.staging");
        this.packages = new File(base, "packages");
        this.cache = new File(base, "cache");
        this.config = new File(base, "config");
        this.tmp = new File(base, "tmp");
        this.home = new File(base, "home");
        this.nativeLibDir = nativeLibDir;
        this.proot = new File(nativeLibDir, "libproot.so");
        this.loader = new File(nativeLibDir, "libproot-loader.so");
        this.tarball = new File(packages, "rootfs.tar.gz");
        this.tarballPart = new File(packages, "rootfs.tar.gz.part");
        this.marker = new File(runtime, "installed.marker");
        this.errorFile = new File(runtime, "install-error.txt");
        this.resolvConf = new File(config, "resolv.conf");
    }

    public void ensureDirs() {
        runtime.mkdirs();
        rootfsParent.mkdirs();
        packages.mkdirs();
        cache.mkdirs();
        new File(cache, "partial").mkdirs();
        config.mkdirs();
        tmp.mkdirs();
        home.mkdirs();
    }

    public boolean prootPresent() {
        return proot.isFile() && proot.length() > 0;
    }

    public boolean loaderPresent() {
        return loader.isFile() && loader.length() > 0;
    }

    /** Shell do guest ja extraido (bash do slim; sh = dash). */
    public boolean rootfsLooksInstalled() {
        return new File(rootfs, "bin/bash").exists()
                || new File(rootfs, "usr/bin/bash").exists()
                || new File(rootfs, "bin/sh").exists();
    }
}
