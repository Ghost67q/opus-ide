package com.opus.engine.buildgradler;

import android.content.Context;
import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;
import com.opus.engine.Toolchain;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;

/**
 * debug.keystore padrao no ANDROID_USER_HOME, como o
 * Android Studio mantem em ~/.android: existe antes do
 * build e o AGP so valida/assina, nunca cria. Criar no
 * meio do build (validateSigningDebug) depende do
 * BouncyCastle do classpath do daemon, que vem das
 * dependencias do projeto e pode desencontrar versao
 * (NoSuchFieldError xmss_SHAKE128_512ph no bcpkix
 * contra bcprov antigo) — ambiente pronto nao expoe
 * o build a isso. Keystore existente valida (alias
 * androiddebugkey, senhas padrao, certificado vigente)
 * nunca e tocada; invalida/vazia/expirada sai pra
 * backup nomeado e a da IDE entra no lugar, com aviso.
 */
final class GradleDebugKeystore {

    private GradleDebugKeystore() {}

    private static final char[] PASSWORD =
            "android".toCharArray();
    private static final String ALIAS = "androiddebugkey";

    static void ensure(Context ctx, File tools,
            BuildEngine.Listener log) throws Exception {
        File dir = new File(tools, ".android");
        dir.mkdirs();
        File target = new File(dir, "debug.keystore");
        if (target.isFile() && isValid(target)) return;
        boolean existed = target.exists();
        byte[] bytes = sourceBytes(ctx);
        File tmp = new File(dir,
                "debug.keystore.opus-tmp");
        Files.writeBytes(tmp, bytes);
        if (!isValid(tmp)) {
            tmp.delete();
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_252",
                    "debug.keystore da IDE invalida;"
                    + " reinstale a IDE"));
        }
        if (existed) {
            File backup = new File(dir,
                    "debug.keystore.invalida-"
                    + System.currentTimeMillis());
            if (!target.renameTo(backup)) {
                tmp.delete();
                throw new IllegalStateException(
                        EngineTexts.t("s_tx_eng_252",
                        "debug.keystore da IDE invalida;"
                        + " reinstale a IDE"));
            }
            log.onLog(EngineTexts.t("s_tx_eng_251",
                    "  aviso: debug.keystore invalida;"
                    + " guardada em {0} e substituida",
                    backup.getName()));
        }
        if (!tmp.renameTo(target)) {
            tmp.delete();
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_252",
                    "debug.keystore da IDE invalida;"
                    + " reinstale a IDE"));
        }
        if (!existed) {
            log.onLog(EngineTexts.t("s_tx_eng_250",
                    "  debug.keystore padrao instalada"
                    + " em .android"));
        }
    }

    /** Extraida da toolchain; sem extracao, o asset. */
    private static byte[] sourceBytes(Context ctx)
            throws Exception {
        File extracted = Toolchain.debugKeystore(ctx);
        if (extracted.isFile() && extracted.length() > 0) {
            return Files.readBytes(extracted);
        }
        InputStream in = ctx.getAssets().open(
                "toolchain/debug.keystore");
        try {
            return Files.readAll(in);
        } finally {
            in.close();
        }
    }

    /**
     * O que o AGP exige da debug padrao: abre com a
     * senha padrao, tem a chave androiddebugkey
     * recuperavel com ela e certificado vigente.
     * PKCS12 (a da IDE) e JKS (a que o AGP/Studio
     * criava) sao aceitos.
     */
    static boolean isValid(File file) {
        if (!file.isFile() || file.length() == 0) {
            return false;
        }
        String[] types = {"PKCS12", "JKS"};
        for (String type : types) {
            try {
                KeyStore store =
                        KeyStore.getInstance(type);
                InputStream in =
                        new FileInputStream(file);
                try {
                    store.load(in, PASSWORD);
                } finally {
                    in.close();
                }
                if (!store.isKeyEntry(ALIAS)) continue;
                if (store.getKey(ALIAS, PASSWORD)
                        == null) {
                    continue;
                }
                Certificate cert =
                        store.getCertificate(ALIAS);
                if (!(cert instanceof X509Certificate)) {
                    continue;
                }
                ((X509Certificate) cert).checkValidity();
                return true;
            } catch (Exception ignored) {
                // Tipo errado ou arquivo quebrado:
                // tenta o outro tipo.
            }
        }
        return false;
    }
}
