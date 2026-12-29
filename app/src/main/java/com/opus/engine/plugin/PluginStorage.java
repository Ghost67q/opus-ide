package com.opus.engine.plugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * Storage persistente de um plugin: chave -> valor JSON,
 * num arquivo proprio fora da pasta instalada
 * (filesDir/plugin-data/<id>/storage.json), entao
 * atualizar/reinstalar o plugin nao apaga os dados.
 * Escrita atomica (tmp + rename). Limites aplicados em
 * toda escrita; estourar = erro claro pro plugin, nada
 * gravado pela metade.
 */
public final class PluginStorage {

    /** Teto total serializado por plugin. */
    public static final long MAX_TOTAL_BYTES =
            5L * 1024 * 1024;
    /** Teto de um valor serializado. */
    public static final int MAX_VALUE_BYTES = 256 * 1024;
    public static final int MAX_KEY_CHARS = 256;
    public static final int MAX_KEYS = 1000;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final File file;

    public PluginStorage(File dataDir) {
        this.file = new File(dataDir, "storage.json");
    }

    public File file() {
        return file;
    }

    /** {exists, value} — value ausente se nao existe. */
    public synchronized JSONObject get(String key)
            throws Exception {
        checkKey(key);
        JSONObject root = read();
        JSONObject out = new JSONObject();
        if (root.has(key)) {
            out.put("exists", true);
            out.put("value", root.get(key));
        } else {
            out.put("exists", false);
        }
        return out;
    }

    public synchronized JSONObject set(String key, Object value)
            throws Exception {
        checkKey(key);
        if (value == null || value == JSONObject.NULL) {
            throw new Exception("storage.set sem valor "
                    + "(use remove pra apagar)");
        }
        String serialized = wrap(value).toString();
        int valueBytes = serialized.getBytes(UTF8).length;
        if (valueBytes > MAX_VALUE_BYTES) {
            throw new Exception("Valor grande demais pro "
                    + "storage (" + valueBytes + " bytes, teto "
                    + MAX_VALUE_BYTES + ")");
        }
        JSONObject root = read();
        if (!root.has(key) && root.length() >= MAX_KEYS) {
            throw new Exception("Storage cheio ("
                    + MAX_KEYS + " chaves)");
        }
        root.put(key, value);
        String text = root.toString();
        long total = text.getBytes(UTF8).length;
        if (total > MAX_TOTAL_BYTES) {
            throw new Exception("Storage cheio (" + total
                    + " bytes, teto " + MAX_TOTAL_BYTES + ")");
        }
        writeAtomic(text);
        JSONObject out = new JSONObject();
        out.put("bytes", total);
        return out;
    }

    public synchronized JSONObject remove(String key)
            throws Exception {
        checkKey(key);
        JSONObject root = read();
        boolean existed = root.has(key);
        if (existed) {
            root.remove(key);
            writeAtomic(root.toString());
        }
        JSONObject out = new JSONObject();
        out.put("removed", existed);
        return out;
    }

    public synchronized JSONObject clear() throws Exception {
        writeAtomic("{}");
        return new JSONObject();
    }

    /** {keys: [...]} ordenadas. */
    public synchronized JSONObject keys() throws Exception {
        JSONObject root = read();
        List<String> keys = new ArrayList<String>();
        Iterator<String> it = root.keys();
        while (it.hasNext()) keys.add(it.next());
        Collections.sort(keys);
        JSONObject out = new JSONObject();
        out.put("keys", new JSONArray(keys));
        return out;
    }

    /** Bytes atuais do arquivo (0 se nunca gravou). */
    public synchronized long sizeBytes() {
        return file.isFile() ? file.length() : 0;
    }

    private static void checkKey(String key) throws Exception {
        if (key == null || key.length() == 0
                || key.length() > MAX_KEY_CHARS) {
            throw new Exception("Chave de storage inválida "
                    + "(1 a " + MAX_KEY_CHARS + " chars)");
        }
    }

    private static JSONObject wrap(Object value)
            throws Exception {
        JSONObject holder = new JSONObject();
        holder.put("v", value);
        return holder;
    }

    private JSONObject read() throws Exception {
        if (!file.isFile()) return new JSONObject();
        if (file.length() > MAX_TOTAL_BYTES + 65536) {
            throw new Exception("Storage corrompido "
                    + "(grande demais)");
        }
        try {
            InputStream in = new FileInputStream(file);
            try {
                ByteArrayOutputStream out =
                        new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                }
                return new JSONObject(
                        new String(out.toByteArray(), UTF8));
            } finally {
                in.close();
            }
        } catch (Exception e) {
            // Nao apagar dado do plugin em silencio: erro
            // nomeado, arquivo fica pra inspecao.
            throw new Exception("Storage corrompido: "
                    + e.getMessage());
        }
    }

    private void writeAtomic(String text) throws Exception {
        File dir = file.getParentFile();
        if (dir != null) dir.mkdirs();
        File tmp = new File(dir, "storage.json.tmp");
        OutputStream out = new FileOutputStream(tmp);
        try {
            out.write(text.getBytes(UTF8));
            out.flush();
        } finally {
            out.close();
        }
        if (!tmp.renameTo(file)) {
            // Rename pode falhar se destino existe em
            // alguns FS: apaga e tenta de novo uma vez.
            file.delete();
            if (!tmp.renameTo(file)) {
                tmp.delete();
                throw new Exception(
                        "Não foi possível gravar o storage");
            }
        }
    }
}
