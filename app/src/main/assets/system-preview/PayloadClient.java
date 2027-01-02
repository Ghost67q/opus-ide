package opus.systempreview;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Canal local com a Opus IDE: autentica com o token do
 * projeto, recebe so as entradas do payload cujo hash
 * mudou (dex, .so, assets, recursos) e mantem heartbeat.
 * Sem handshake novo neste processo, nada executa.
 */
final class PayloadClient {

    interface Listener {
        void onProgress(String text);
        void onReady(File payloadApk, String meta,
                     String payloadHash);
        void onError(String message);
        void onIdeGone();
    }

    private final File baseDir;
    private final Listener listener;
    private volatile Socket socket;
    private volatile boolean ready;

    PayloadClient(File baseDir, Listener listener) {
        this.baseDir = baseDir;
        this.listener = listener;
    }

    void connect(final int port, final String token,
                 final String previewPackage) {
        new Thread(new Runnable() {
            @Override public void run() {
                runConnect(port, token, previewPackage);
            }
        }, "opus-system-preview").start();
    }

    void close() {
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {}
    }

    private void runConnect(int port, String token,
                            String previewPackage) {
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(
                    "127.0.0.1", port), 5000);
            socket.setSoTimeout(30000);
            DataInputStream in = new DataInputStream(
                    new BufferedInputStream(
                            socket.getInputStream()));
            DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(
                            socket.getOutputStream()));
            out.writeUTF("HELLO");
            out.writeUTF(token == null ? "" : token);
            out.writeUTF(previewPackage == null
                    ? "" : previewPackage);
            out.flush();
            String reply = in.readUTF();
            if (!"OK".equals(reply)) {
                listener.onError(reply);
                return;
            }
            String meta = in.readUTF();
            int count = in.readInt();
            List<String[]> wanted =
                    new ArrayList<String[]>();
            Map<String, String> hashes =
                    new HashMap<String, String>();
            for (int i = 0; i < count; i++) {
                String name = in.readUTF();
                String hash = in.readUTF();
                long size = in.readLong();
                wanted.add(new String[]{name, hash,
                        String.valueOf(size)});
                hashes.put(name, hash);
            }
            File entriesDir = new File(baseDir, "entries");
            entriesDir.mkdirs();
            // Informa o que ja tem (hash conferido no
            // disco): a IDE so manda o que mudou.
            List<String[]> missing =
                    new ArrayList<String[]>();
            for (String[] entry : wanted) {
                File file = entryFile(entriesDir, entry[0]);
                if (!file.isFile()
                        || !entry[1].equals(sha256(file))) {
                    missing.add(entry);
                }
            }
            out.writeInt(missing.size());
            for (String[] entry : missing) {
                out.writeUTF(entry[0]);
            }
            out.flush();
            listener.onProgress("Recebendo "
                    + missing.size() + " de " + count
                    + " arquivos");
            for (int i = 0; i < missing.size(); i++) {
                String name = in.readUTF();
                long size = in.readLong();
                File file = entryFile(entriesDir, name);
                file.getParentFile().mkdirs();
                File tmp = new File(file.getParentFile(),
                        file.getName() + ".part");
                FileOutputStream fos =
                        new FileOutputStream(tmp);
                byte[] buf = new byte[65536];
                long left = size;
                while (left > 0) {
                    int n = in.read(buf, 0,
                            (int) Math.min(buf.length, left));
                    if (n < 0) {
                        throw new java.io.IOException(
                                "conexao cortada");
                    }
                    fos.write(buf, 0, n);
                    left -= n;
                }
                fos.close();
                if (!hashes.get(name).equals(sha256(tmp))) {
                    tmp.delete();
                    throw new java.io.IOException(
                            "hash invalido: " + name);
                }
                if (file.exists()) file.delete();
                tmp.renameTo(file);
                file.setReadOnly();
            }
            // Remove entradas que sairam do payload.
            prune(entriesDir, entriesDir, hashes);
            File payload = rebuildPayload(entriesDir,
                    wanted);
            out.writeUTF("READY");
            out.flush();
            ready = true;
            listener.onReady(payload, meta,
                    sha256(payload));
            // Heartbeat: IDE fechada = socket cai =
            // preview nao continua como app final.
            socket.setSoTimeout(0);
            while (true) {
                String ping = in.readUTF();
                if ("PING".equals(ping)) {
                    out.writeUTF("PONG");
                    out.flush();
                } else if ("RELOAD".equals(ping)) {
                    listener.onIdeGone();
                    return;
                }
            }
        } catch (Exception e) {
            if (ready) {
                listener.onIdeGone();
            } else {
                listener.onError(e.getMessage() == null
                        ? e.getClass().getSimpleName()
                        : e.getMessage());
            }
        }
    }

    private File entryFile(File entriesDir, String name) {
        String safe = name.replace('\\', '/');
        if (safe.startsWith("/") || safe.contains("..")) {
            safe = safe.replace("..", "_");
        }
        return new File(entriesDir, safe);
    }

    private void prune(File root, File dir,
                       Map<String, String> keep) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) {
                prune(root, file, keep);
            } else {
                String rel = root.toURI().relativize(
                        file.toURI()).getPath();
                if (!keep.containsKey(rel)) {
                    file.setWritable(true);
                    file.delete();
                }
            }
        }
    }

    /** Payload reconstruido das entradas guardadas. */
    private File rebuildPayload(File entriesDir,
                                List<String[]> wanted)
            throws Exception {
        File payload = new File(baseDir, "payload.apk");
        File tmp = new File(baseDir, "payload.apk.part");
        ZipOutputStream zip = new ZipOutputStream(
                new BufferedOutputStream(
                        new FileOutputStream(tmp)));
        byte[] buf = new byte[65536];
        for (String[] entry : wanted) {
            File file = entryFile(entriesDir, entry[0]);
            ZipEntry zipEntry = new ZipEntry(entry[0]);
            // .so e dex sem compressao: o classloader e
            // o linker leem direto do zip.
            if (entry[0].endsWith(".so")
                    || entry[0].endsWith(".dex")) {
                zipEntry.setMethod(ZipEntry.STORED);
                zipEntry.setSize(file.length());
                zipEntry.setCompressedSize(file.length());
                zipEntry.setCrc(crc32(file));
            }
            zip.putNextEntry(zipEntry);
            FileInputStream fis = new FileInputStream(file);
            int n;
            while ((n = fis.read(buf)) != -1) {
                zip.write(buf, 0, n);
            }
            fis.close();
            zip.closeEntry();
        }
        zip.close();
        if (payload.exists()) {
            payload.setWritable(true);
            payload.delete();
        }
        tmp.renameTo(payload);
        payload.setReadOnly();
        return payload;
    }

    static String sha256(File file) throws Exception {
        MessageDigest digest =
                MessageDigest.getInstance("SHA-256");
        FileInputStream in = new FileInputStream(file);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) != -1) {
            digest.update(buf, 0, n);
        }
        in.close();
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static long crc32(File file) throws Exception {
        java.util.zip.CRC32 crc =
                new java.util.zip.CRC32();
        FileInputStream in = new FileInputStream(file);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) != -1) {
            crc.update(buf, 0, n);
        }
        in.close();
        return crc.getValue();
    }
}