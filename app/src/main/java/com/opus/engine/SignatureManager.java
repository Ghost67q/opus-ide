package com.opus.engine;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Assinaturas salvas da IDE: keystores PKCS12 criadas dentro do app
 * (files/signatures), com índice para listar, editar o nome,
 * visualizar detalhes e excluir. A senha fica só nas preferências
 * privadas da IDE. O certificado autoassinado é gerado em DER
 * manualmente (sem biblioteca externa).
 */
public final class SignatureManager {

    public static final class Saved {
        public String id = "";
        public String name = "";
        public String alias = "";
        public String fileName = "";
        public long createdAt;
        public String subject = "";
        public String fingerprint = "";
        public long validUntil;
    }

    private SignatureManager() {}

    private static File dir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "signatures");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static File indexFile(Context ctx) {
        return new File(dir(ctx), "index.json");
    }

    public static synchronized List<Saved> list(Context ctx) {
        List<Saved> out = new ArrayList<Saved>();
        try {
            File index = indexFile(ctx);
            if (!index.isFile()) return out;
            JSONArray array = new JSONArray(Files.readText(index));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                Saved saved = new Saved();
                saved.id = item.optString("id");
                saved.name = item.optString("name");
                saved.alias = item.optString("alias");
                saved.fileName = item.optString("fileName");
                saved.createdAt = item.optLong("createdAt");
                saved.subject = item.optString("subject");
                saved.fingerprint = item.optString("fingerprint");
                saved.validUntil = item.optLong("validUntil");
                if (new File(dir(ctx), saved.fileName).isFile()) out.add(saved);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static synchronized void saveIndex(Context ctx, List<Saved> list) {
        try {
            JSONArray array = new JSONArray();
            for (Saved saved : list) {
                JSONObject item = new JSONObject();
                item.put("id", saved.id);
                item.put("name", saved.name);
                item.put("alias", saved.alias);
                item.put("fileName", saved.fileName);
                item.put("createdAt", saved.createdAt);
                item.put("subject", saved.subject);
                item.put("fingerprint", saved.fingerprint);
                item.put("validUntil", saved.validUntil);
                array.put(item);
            }
            Files.writeText(indexFile(ctx), array.toString());
        } catch (Throwable ignored) {}
    }

    public static File fileOf(Context ctx, Saved saved) {
        return new File(dir(ctx), saved.fileName);
    }

    public static String password(Context ctx, Saved saved) {
        return Prefs.signStorePassword(ctx, "saved:" + saved.id);
    }

    /** Cria keystore PKCS12 nova (RSA 2048, validade em anos). */
    public static synchronized Saved create(Context ctx, String name,
                                            String alias, String password,
                                            String commonName, int years)
            throws Exception {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Dê um nome para a assinatura");
        }
        if (password == null || password.length() < 6) {
            throw new IllegalArgumentException(
                    "A senha precisa de pelo menos 6 caracteres");
        }
        String cleanAlias = alias == null || alias.trim().isEmpty()
                ? "opus" : alias.trim();
        String cn = commonName == null || commonName.trim().isEmpty()
                ? name.trim() : commonName.trim();

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        long now = System.currentTimeMillis();
        long until = now + (long) Math.max(1, years) * 365L * 24 * 3600 * 1000;
        byte[] certDer = selfSigned(pair, cn, now, until);
        X509Certificate cert = (X509Certificate) CertificateFactory
                .getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(certDer));

        Saved saved = new Saved();
        saved.id = String.valueOf(now);
        saved.name = name.trim();
        saved.alias = cleanAlias;
        saved.fileName = "assinatura-" + now + ".p12";
        saved.createdAt = now;
        saved.subject = cert.getSubjectX500Principal().getName();
        saved.validUntil = cert.getNotAfter().getTime();
        saved.fingerprint = fingerprint(certDer);

        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        store.setKeyEntry(cleanAlias, pair.getPrivate(),
                password.toCharArray(),
                new java.security.cert.Certificate[]{cert});
        FileOutputStream out = new FileOutputStream(fileOf(ctx, saved));
        try {
            store.store(out, password.toCharArray());
        } finally {
            out.close();
        }
        Prefs.setSignStorePassword(ctx, "saved:" + saved.id, password);
        Prefs.setSignKeyPassword(ctx, "saved:" + saved.id, password);
        List<Saved> all = list(ctx);
        all.add(0, saved);
        saveIndex(ctx, all);
        return saved;
    }

    public static synchronized void rename(Context ctx, Saved saved,
                                           String newName) {
        List<Saved> all = list(ctx);
        for (Saved item : all) {
            if (item.id.equals(saved.id)) item.name = newName.trim();
        }
        saveIndex(ctx, all);
    }

    public static synchronized void delete(Context ctx, Saved saved) {
        List<Saved> all = list(ctx);
        List<Saved> kept = new ArrayList<Saved>();
        for (Saved item : all) {
            if (!item.id.equals(saved.id)) kept.add(item);
        }
        File file = fileOf(ctx, saved);
        if (file.exists()) file.delete();
        Prefs.setSignStorePassword(ctx, "saved:" + saved.id, "");
        Prefs.setSignKeyPassword(ctx, "saved:" + saved.id, "");
        saveIndex(ctx, kept);
    }

    private static String fingerprint(byte[] der) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(der);
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) {
            if (sb.length() > 0) sb.append(':');
            sb.append(String.format(Locale.US, "%02X", b & 0xFF));
        }
        return sb.toString();
    }

    // ---------- certificado X.509 autoassinado (DER manual) ----------

    private static byte[] selfSigned(KeyPair pair, String cn,
                                     long from, long until) throws Exception {
        byte[] algId = seq(concat(
                oid(new int[]{1, 2, 840, 113549, 1, 1, 11}), // sha256WithRSA
                new byte[]{0x05, 0x00}));
        byte[] name = seq(set(seq(concat(
                oid(new int[]{2, 5, 4, 3}), utf8(cn)))));
        byte[] validity = seq(concat(utcTime(from), utcTime(until)));
        byte[] spki = pair.getPublic().getEncoded();
        byte[] tbs = seq(concat(
                explicit(0, integer(BigInteger.valueOf(2))),
                integer(BigInteger.valueOf(from)),
                algId, name, validity, name, spki));
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(pair.getPrivate());
        signer.update(tbs);
        byte[] signature = signer.sign();
        return seq(concat(tbs, algId, bitString(signature)));
    }

    private static byte[] length(int len) {
        if (len < 128) return new byte[]{(byte) len};
        int bytes = 0;
        int tmp = len;
        while (tmp > 0) { bytes++; tmp >>= 8; }
        byte[] out = new byte[bytes + 1];
        out[0] = (byte) (0x80 | bytes);
        for (int i = bytes; i >= 1; i--) {
            out[i] = (byte) (len & 0xFF);
            len >>= 8;
        }
        return out;
    }

    private static byte[] tlv(int tag, byte[] content) {
        return concat(new byte[]{(byte) tag}, length(content.length), content);
    }

    private static byte[] seq(byte[] content) { return tlv(0x30, content); }
    private static byte[] set(byte[] content) { return tlv(0x31, content); }
    private static byte[] utf8(String value) throws Exception {
        return tlv(0x0C, value.getBytes("UTF-8"));
    }

    private static byte[] integer(BigInteger value) {
        return tlv(0x02, value.toByteArray());
    }

    private static byte[] explicit(int number, byte[] content) {
        return tlv(0xA0 + number, content);
    }

    private static byte[] bitString(byte[] content) {
        return tlv(0x03, concat(new byte[]{0}, content));
    }

    private static byte[] utcTime(long millis) {
        SimpleDateFormat format = new SimpleDateFormat("yyMMddHHmmss'Z'",
                Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        try {
            return tlv(0x17, format.format(new Date(millis)).getBytes("UTF-8"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] oid(int[] parts) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(parts[0] * 40 + parts[1]);
        for (int i = 2; i < parts.length; i++) {
            int value = parts[i];
            int[] stack = new int[5];
            int count = 0;
            stack[count++] = value & 0x7F;
            value >>= 7;
            while (value > 0) {
                stack[count++] = 0x80 | (value & 0x7F);
                value >>= 7;
            }
            for (int j = count - 1; j >= 0; j--) body.write(stack[j]);
        }
        return tlv(0x06, body.toByteArray());
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }
}
