package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import com.opus.engine.Files;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Bibliotecas nativas do pacote do guest: ABI,
 * lista e copia isolada por execucao.
 */
final class SandboxPackageNative {

    final SandboxPackage pkg;

    SandboxPackageNative(SandboxPackage pkg) {
        this.pkg = pkg;
    }

    /**
     * Pasta da ABI do aparelho, na ordem de preferência
     * dele (Build.SUPPORTED_ABIS): aparelho 64 bits pega
     * arm64-v8a, 32 bits pega armeabi-v7a.
     */
    File abiDir() {
        File[] abis = pkg.libDir.listFiles();
        if (abis == null) return null;
        for (String wanted : android.os.Build.SUPPORTED_ABIS) {
            for (File abi : abis) {
                if (abi.isDirectory()
                        && wanted.equals(abi.getName())) {
                    return abi;
                }
            }
        }
        // Sem ABI do aparelho (ex.: só x86 num ARM): nenhuma
        // pasta é entregue. .so de outra arquitetura nunca
        // carrega aqui e o erro do guest nomeia a lib.
        return null;
    }

    /** Bibliotecas nativas extraídas da ABI escolhida. */
    public List<File> nativeLibFiles() {
        List<File> out = new ArrayList<File>();
        File abi = abiDir();
        if (abi == null) return out;
        File[] libs = abi.listFiles();
        if (libs != null) {
            for (File lib : libs) {
                if (lib.isFile()
                        && lib.getName().endsWith(".so")) {
                    out.add(lib);
                }
            }
        }
        Collections.sort(out);
        return out;
    }

    /**
     * Cópia isolada das .so para uma execução do preview.
     *
     * O Android não deixa a mesma biblioteca (mesmo caminho)
     * ser aberta por dois ClassLoaders no mesmo processo:
     * executar o preview de novo com um DexClassLoader novo
     * apontando para package/lib/... dava
     * UnsatisfiedLinkError "already opened by ClassLoader".
     * Cada execução carrega de um caminho próprio, então o
     * System.loadLibrary do app abre limpo, com estado
     * nativo fresco. Devolve null se não há .so.
     */
    public File prepareRunNativeLibDir(File runsRoot, String runId)
            throws Exception {
        List<File> libs = nativeLibFiles();
        if (libs.isEmpty()) return null;
        File abi = abiDir();
        File outDir = new File(new File(runsRoot, runId),
                abi.getName());
        outDir.mkdirs();
        byte[] buffer = new byte[16384];
        for (File lib : libs) {
            File out = new File(outDir, lib.getName());
            java.io.FileInputStream in =
                    new java.io.FileInputStream(lib);
            try {
                FileOutputStream fos = new FileOutputStream(out);
                try {
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        fos.write(buffer, 0, read);
                    }
                } finally {
                    fos.close();
                }
            } finally {
                in.close();
            }
            out.setReadable(true, false);
            out.setExecutable(true, false);
        }
        return outDir;
    }
}
