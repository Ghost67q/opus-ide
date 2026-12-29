package com.opus.engine;

import android.content.Context;

import com.opus.engine.buildgradler.GradleArchive;
import com.opus.engine.linux.GuestExec;
import com.opus.engine.process.ExecEnvironment;
import com.opus.engine.process.ProcessCommand;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Binários nativos (clang/lld/aapt2 + runtime) baixados dos
 * pacotes aarch64 oficiais do Termux pra filesDir/toolchain/
 * native-bin — fora do APK. Executam via /system/bin/linker64
 * + exec-shim (W^X bloqueia exec direto da pasta do app).
 * Prova no aparelho: clang 21.1.8 compilando+linkando C/C++
 * e aapt2 respondendo a partir da pasta baixada.
 */
public final class NativeBin {

    private static final String BASE =
            "https://packages.termux.dev/apt/termux-main/";

    // Fecho de dependências (readelf NEEDED) de clang/lld/aapt2.
    private static final String[] PACKAGES = {
            "pool/main/c/clang/clang_21.1.8-3_aarch64.deb",
            "pool/main/l/lld/lld_21.1.8-3_aarch64.deb",
            "pool/main/libl/libllvm/libllvm_21.1.8-3_aarch64.deb",
            "pool/main/libc/libc++/libc++_30_aarch64.deb",
            "pool/main/libf/libffi/libffi_3.8.3_aarch64.deb",
            "pool/main/libx/libxml2/libxml2_2.15.4-1_aarch64.deb",
            "pool/main/libi/libiconv/libiconv_1.19.1_aarch64.deb",
            "pool/main/liba/libandroid-glob/"
                    + "libandroid-glob_0.6-3_aarch64.deb",
            "pool/main/z/zlib/zlib_1.4_aarch64.deb",
            "pool/main/z/zstd/zstd_1.6.0_aarch64.deb",
            "pool/main/libl/liblzma/liblzma_5.8.5_aarch64.deb",
            "pool/main/a/aapt2/aapt2_16.0.0.4-4_aarch64.deb",
            "pool/main/a/abseil-cpp/"
                    + "abseil-cpp_20260817.0_aarch64.deb",
            "pool/main/libp/libprotobuf/"
                    + "libprotobuf_2%3a36.2-1_aarch64.deb",
            "pool/main/f/fmt/fmt_1%3a12.2.1_aarch64.deb",
            "pool/main/libe/libexpat/libexpat_2.11.0_aarch64.deb",
            "pool/main/libp/libpng/libpng_1.6.59_aarch64.deb",
            "pool/main/libz/libzopfli/libzopfli_1.0.3-5_aarch64.deb",
    };

    private static final String[] KEEP_BINS = {"clang-21", "lld", "aapt2"};

    private NativeBin() {}

    public static File dir(Context ctx) {
        return new File(Toolchain.toolchainDir(ctx), "native-bin");
    }

    public static File binDir(Context ctx) {
        return new File(dir(ctx), "bin");
    }

    public static File libDir(Context ctx) {
        return new File(dir(ctx), "lib");
    }

    public static File clang(Context ctx) {
        return new File(binDir(ctx), "clang-21");
    }

    public static File lld(Context ctx) {
        return new File(binDir(ctx), "lld");
    }

    public static File aapt2(Context ctx) {
        return new File(binDir(ctx), "aapt2");
    }

    public static boolean ready(Context ctx) {
        return clang(ctx).length() > 10000
                && lld(ctx).length() > 10000
                && aapt2(ctx).length() > 10000
                && new File(libDir(ctx), "libLLVM.so").length() > 1000000
                && new File(libDir(ctx), "libclang-cpp.so").length() > 1000000;
    }

    /** Baixa e extrai os pacotes que faltam (idempotente). */
    public static void ensure(Context ctx, Toolchain.Progress progress,
                              float from, float to) throws Exception {
        if (ready(ctx)) {
            // Instalacao anterior a regra do nome-sombra:
            // limpa o que ja esta na pasta.
            pruneSystemShadowLibs(libDir(ctx));
            ensureLdLld(ctx);
            return;
        }
        File root = dir(ctx);
        File bin = binDir(ctx);
        File lib = libDir(ctx);
        bin.mkdirs();
        lib.mkdirs();
        File work = new File(Toolchain.toolchainDir(ctx), "native-bin-work");
        work.mkdirs();
        for (int i = 0; i < PACKAGES.length; i++) {
            String path = PACKAGES[i];
            String name = path.substring(path.lastIndexOf('/') + 1);
            float f0 = from + (to - from) * i / PACKAGES.length;
            float f1 = from + (to - from) * (i + 1) / PACKAGES.length;
            if (progress != null) {
                progress.onProgress(EngineTexts.t("s_tx_eng_157", "Baixando {0}…", name), f0);
            }
            File deb = new File(work, "pkg.deb");
            download(BASE + path, deb, progress, f0, f1, name);
            File dataTar = GradleArchive.extractDebData(deb, work);
            deb.delete();
            File staging = new File(work, "staging");
            Files.deleteRecursive(staging);
            staging.mkdirs();
            InputStream xz = GradleArchive.openXz(ctx, work, dataTar,
                    logAdapter(progress, f0));
            GradleArchive.untar(xz, staging);
            dataTar.delete();
            File usr = new File(staging,
                    "data/data/com.termux/files/usr");
            copyBins(new File(usr, "bin"), bin);
            copyLibs(new File(usr, "lib"), lib);
            Files.deleteRecursive(staging);
        }
        ensureLdLld(ctx);
        for (String keep : KEEP_BINS) {
            new File(bin, keep).setExecutable(true);
        }
        Files.deleteRecursive(work);
        if (!ready(ctx)) {
            throw new IllegalStateException(EngineTexts.t("s_tx_eng_158", "Binarios nativos incompletos em {0}",
                            root.getAbsolutePath()));
        }
    }

    /**
     * ld.lld ao lado do clang: o driver procura esse nome
     * (-fuse-ld=lld). Recriado sempre — setup interrompido
     * depois dos binários deixava ready() true sem o link, e
     * o driver caía no ld.lld do sysroot, fora do padrão do
     * exec-shim, batendo no W^X no link.
     */
    private static void ensureLdLld(Context ctx) throws Exception {
        File bin = binDir(ctx);
        bin.mkdirs();
        for (String keep : KEEP_BINS) {
            new File(bin, keep).setExecutable(true);
        }
        // Cópia real, não symlink: o driver executa esse caminho
        // via execv (libLLVM) e symlink em filesDir já falhou no
        // link ("Program could not be executed") mesmo com o
        // clang regular executando. Cópia só quando difere.
        File ldLld = new File(bin, "ld.lld");
        File target = lld(ctx);
        if (!ldLld.isFile() || ldLld.length() != target.length()
                || isSymlink(ldLld)) {
            // Atômico (tmp único + rename por cima): nunca apagar
            // o ld.lld que um job paralelo pode estar executando.
            File tmp = new File(bin, "ld.lld.tmp-"
                    + System.nanoTime());
            Files.copy(target, tmp);
            tmp.setExecutable(true);
            if (!tmp.renameTo(ldLld)) {
                tmp.delete();
                throw new IllegalStateException(
                        "não consegui atualizar " + ldLld);
            }
        }
        ldLld.setExecutable(true);
    }

    private static boolean isSymlink(File file) {
        try {
            return !file.getAbsolutePath().equals(
                    file.getCanonicalPath());
        } catch (Exception e) {
            return false;
        }
    }

    private static void copyBins(File from, File to) throws Exception {
        File[] files = from.listFiles();
        if (files == null) return;
        for (File file : files) {
            boolean keep = false;
            for (String name : KEEP_BINS) {
                if (name.equals(file.getName())) keep = true;
            }
            if (keep && file.isFile()) {
                Files.copy(file, new File(to, file.getName()));
            }
        }
    }

    private static void copyLibs(File from, File to) throws Exception {
        File[] files = from.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isFile() && file.getName().contains(".so")) {
                // Nome-sombra do sistema nao entra (ver
                // isSystemShadowLib): o consumidor pede o
                // SONAME versionado, nao o symlink de dev.
                if (isSystemShadowLib(file)) continue;
                // Nomes versionados (libxml2.so.16) ficam como
                // estão: em filesDir não há a restrição do
                // PackageManager, então nenhum SONAME é reescrito.
                Files.copy(file, new File(to, file.getName()));
            }
        }
    }

    /**
     * Nome-sombra de lib do sistema: arquivo libX.so cujo
     * SONAME e outro (libX.so.N, o symlink de dev dos
     * pacotes Termux materializado como copia) e o sistema
     * tem uma libX.so propria. No LD_LIBRARY_PATH ele vence
     * a do sistema e quebra quem pede a do sistema: provado
     * com liblzma.so (SONAME liblzma.so.5, sem os Xzs_* da
     * liblzma do sistema) derrubando o dlopen da
     * libsqlitejdbc Android via libandroid -> libunwindstack
     * (NEEDED liblzma.so, simbolo Xzs_Construct). Quem
     * consome a lib do Termux pede o SONAME versionado
     * (libz.so.1, libexpat.so.1, liblzma.so.5...), entao o
     * nome pelado nunca e o que o linker procura; nome
     * pelado com SONAME igual (libcurl.so, libLLVM.so)
     * fica, e o que o consumidor pede.
     */
    public static boolean isSystemShadowLib(File file) {
        return isSystemShadowLib(file.getName(), file);
    }

    /** Idem, com o nome de destino separado do arquivo de
     *  origem (symlink absoluto resolvido pelo alvo). */
    public static boolean isSystemShadowLib(String destName,
            File content) {
        if (!destName.endsWith(".so")) return false;
        String soname = elfSoname(content);
        return soname != null && !soname.equals(destName)
                && systemLibExists(destName);
    }

    /**
     * Apaga nomes-sombra ja instalados numa pasta de libs
     * (instalacao anterior a regra). Devolve os nomes
     * removidos, pra log nomeado de quem chamou.
     */
    public static List<String> pruneSystemShadowLibs(File dir) {
        List<String> removed = new ArrayList<String>();
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return removed;
        for (File file : files) {
            if (file.isFile() && isSystemShadowLib(file)
                    && file.delete()) {
                removed.add(file.getName());
            }
        }
        return removed;
    }

    /** Lib com esse nome no sistema (system/vendor/APEX). */
    private static boolean systemLibExists(String name) {
        String[] roots = {"/system/lib64", "/system/lib",
                "/vendor/lib64", "/vendor/lib"};
        for (String root : roots) {
            if (new File(root, name).isFile()) return true;
        }
        File[] modules = new File("/apex").listFiles();
        if (modules != null) {
            for (File module : modules) {
                if (new File(module, "lib64/" + name).isFile()
                        || new File(module,
                                "lib/" + name).isFile()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** DT_SONAME do ELF (32/64 bits, little endian), lendo
     *  so cabecalhos/dynamic/strtab. Null se nao for ELF
     *  ou nao tiver SONAME. */
    private static String elfSoname(File file) {
        java.io.RandomAccessFile raf = null;
        try {
            raf = new java.io.RandomAccessFile(file, "r");
            byte[] ident = new byte[64];
            if (raf.read(ident) < 64 || ident[0] != 0x7f
                    || ident[1] != 'E' || ident[2] != 'L'
                    || ident[3] != 'F') {
                return null;
            }
            boolean is64 = ident[4] == 2;
            java.nio.ByteBuffer head =
                    java.nio.ByteBuffer.wrap(ident);
            head.order(java.nio.ByteOrder.LITTLE_ENDIAN);
            long phOff = is64 ? head.getLong(32)
                    : head.getInt(28) & 0xffffffffL;
            int phEntSize = head.getShort(is64 ? 54 : 42)
                    & 0xffff;
            int phNum = head.getShort(is64 ? 56 : 44) & 0xffff;
            long dynOff = -1;
            long dynSize = 0;
            List<long[]> loads = new ArrayList<long[]>();
            byte[] ph = new byte[Math.max(phEntSize, 56)];
            for (int i = 0; i < phNum; i++) {
                raf.seek(phOff + (long) i * phEntSize);
                if (raf.read(ph, 0, phEntSize) < phEntSize) {
                    break;
                }
                java.nio.ByteBuffer buf =
                        java.nio.ByteBuffer.wrap(ph);
                buf.order(java.nio.ByteOrder.LITTLE_ENDIAN);
                int type = buf.getInt(0);
                long pOffset;
                long pVaddr;
                long pFilesz;
                if (is64) {
                    pOffset = buf.getLong(8);
                    pVaddr = buf.getLong(16);
                    pFilesz = buf.getLong(32);
                } else {
                    pOffset = buf.getInt(4) & 0xffffffffL;
                    pVaddr = buf.getInt(8) & 0xffffffffL;
                    pFilesz = buf.getInt(16) & 0xffffffffL;
                }
                if (type == 1) {
                    loads.add(new long[]{pVaddr, pOffset,
                            pFilesz});
                } else if (type == 2) {
                    dynOff = pOffset;
                    dynSize = pFilesz;
                }
            }
            if (dynOff < 0) return null;
            int entSize = is64 ? 16 : 8;
            long strTabVaddr = -1;
            long sonameOffset = -1;
            byte[] ent = new byte[entSize];
            for (long pos = dynOff;
                    pos + entSize <= dynOff + dynSize;
                    pos += entSize) {
                raf.seek(pos);
                if (raf.read(ent) < entSize) break;
                java.nio.ByteBuffer buf =
                        java.nio.ByteBuffer.wrap(ent);
                buf.order(java.nio.ByteOrder.LITTLE_ENDIAN);
                long tag = is64 ? buf.getLong(0)
                        : buf.getInt(0);
                long val = is64 ? buf.getLong(8)
                        : buf.getInt(4) & 0xffffffffL;
                if (tag == 0) break;
                if (tag == 5) strTabVaddr = val;
                if (tag == 14) sonameOffset = val;
            }
            if (strTabVaddr < 0 || sonameOffset < 0) {
                return null;
            }
            long strTabOff = strTabVaddr;
            for (long[] load : loads) {
                if (strTabVaddr >= load[0]
                        && strTabVaddr < load[0] + load[2]) {
                    strTabOff = load[1]
                            + (strTabVaddr - load[0]);
                    break;
                }
            }
            raf.seek(strTabOff + sonameOffset);
            StringBuilder out = new StringBuilder();
            int b;
            while ((b = raf.read()) > 0 && out.length() < 256) {
                out.append((char) b);
            }
            return out.length() == 0 ? null : out.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (raf != null) {
                try { raf.close(); } catch (Exception ignored) {}
            }
        }
    }

    private static BuildEngine.Listener logAdapter(
            final Toolchain.Progress progress, final float fraction) {
        return new BuildEngine.Listener() {
            @Override public void onLog(String line) {
                if (progress != null) {
                    progress.onProgress(line, fraction);
                }
            }
            @Override public void onStep(String step, float f) {}
        };
    }

    private static void download(String url, File target,
            Toolchain.Progress progress, float from, float to,
            String label) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                new java.net.URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(120000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "OpusIDE");
        if (c.getResponseCode() != 200) {
            throw new IllegalStateException("HTTP "
                    + c.getResponseCode() + " ao baixar " + url);
        }
        long total = c.getContentLengthLong();
        File tmp = new File(target.getAbsolutePath() + ".tmp-"
                + System.nanoTime());
        try (InputStream in = c.getInputStream();
             OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            long done = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                done += n;
                if (progress != null && total > 0) {
                    progress.onProgress(EngineTexts.t("s_tx_eng_159", "Baixando {0}… {1}%", label,
                            done * 100 / total),
                            from + (to - from) * done / total);
                }
            }
        } finally {
            c.disconnect();
        }
        if (!tmp.renameTo(target)) {
            tmp.delete();
            throw new IllegalStateException(
                    "não consegui mover download pra " + target);
        }
    }

    /**
     * Comando pra executar binário baixado (linker64) ou do
     * APK. Delega ao ProcessCommand: native-bin e a raiz de
     * execucao (ELF sob ela vai de linker64, script vai de
     * interpretador); binario do APK/sistema vai direto.
     */
    public static List<String> command(Context ctx, File bin,
                                       List<String> args) {
        ExecEnvironment env = ExecEnvironment.create()
                .execRoot(dir(ctx));
        return ProcessCommand.wrap(bin, args, env);
    }

    public static boolean isDownloaded(Context ctx, File bin) {
        return bin.getAbsolutePath().startsWith(
                dir(ctx).getAbsolutePath());
    }

    /**
     * Ambiente (LD_LIBRARY_PATH/PRELOAD/OPUS_EXE_PATH) do
     * filho, via ExecEnvironment a partir do mapa dado:
     * LD_LIBRARY_PATH exato (baixadas + APK + sysroot),
     * PATH com binarios baixados/sysroot na frente do que
     * ja estava (dedupe), OPUS_EXEC_ROOTS pra o shim
     * resolver neto chamado pelo nome. Mesmo comportamento
     * de antes, com as raizes como acrescimo.
     */
    public static void applyEnv(Context ctx,
            java.util.Map<String, String> env, File bin) {
        String nativeLibDir =
                ctx.getApplicationInfo().nativeLibraryDir;
        ExecEnvironment exec = ExecEnvironment.from(env)
                .exactLibraryPath()
                .libraryPathDir(libDir(ctx));
        if (nativeLibDir != null) {
            exec.libraryPathDir(new File(nativeLibDir));
        }
        exec.libraryPathDir(
                        new File(Toolchain.nativeDir(ctx), "lib"))
                .pathDir(binDir(ctx))
                .pathDir(new File(Toolchain.nativeDir(ctx), "bin"))
                .execRoot(dir(ctx))
                .execRoot(Toolchain.toolchainDir(ctx))
                .env("MALLOC_TAGGED_POINTERS", "0");
        if (isDownloaded(ctx, bin)) {
            exec.env("OPUS_EXE_PATH", bin.getAbsolutePath());
            // Shim íntegro antes de lançar o processo; se a
            // extração falhar, tenta uma vez mais em vez de
            // lançar o filho sem LD_PRELOAD (ele morreria no
            // exec do neto, longe da causa).
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    File shim = Toolchain.execShim(ctx);
                    if (shim.isFile() && shim.length() > 0) {
                        exec.shim(shim);
                        break;
                    }
                } catch (Exception ignored) {}
            }
        }
        // Neto estrangeiro glibc/musl (cmake/ninja baixado
        // por script do projeto) executa via guest/proot.
        GuestExec.configure(exec, ctx);
        exec.applyTo(env);
    }
}
