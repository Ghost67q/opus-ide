package com.opus.engine.sandbox;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto-API do ambiente: reconhece, direto nos dexes extraídos,
 * as chamadas que o app faz — permissões citadas, pedidos de
 * permissão, serviços do sistema e APIs sensíveis — para o
 * ambiente avisar o que será controlado, sem o usuário
 * precisar declarar nada na mão. Não concede nada: permissão
 * vale pelo toggle do usuário (padrão negado).
 *
 * Varredura em stream com buffer fixo (dex grande não entra
 * inteiro na memória) e cache por fingerprint do pacote:
 * relançar o mesmo build não relê os 33 dexes.
 */
public final class SandboxApiScanner {

    public final Set<String> permissions = new LinkedHashSet<String>();
    public final Set<String> calls = new LinkedHashSet<String>();

    static final String[] KNOWN_CALLS = {
            "requestPermissions", "checkSelfPermission", "checkPermission",
            "getSystemService", "startActivity", "startService",
            "sendBroadcast", "getSharedPreferences", "getFilesDir",
            "getExternalFilesDir", "openFileOutput", "getContentResolver",
            "registerReceiver", "requestLocationUpdates", "getLastKnownLocation",
            "MediaRecorder", "CameraManager", "BluetoothAdapter",
            "WifiManager", "NotificationManager", "Vibrator",
            "HttpURLConnection", "Socket", "WebView", "loadUrl"};

    static final Pattern PERMISSION_PATTERN = Pattern.compile(
            "android\\.permission\\.[A-Z_]+");

    /** Sobreposição entre blocos: maior nome procurado cabe. */
    static final int OVERLAP = 256;

    public static SandboxApiScanner scan(SandboxPackage pkg) {
        return scan(pkg, null);
    }

    public static SandboxApiScanner scan(SandboxPackage pkg,
                                         File cacheFile) {
        if (cacheFile != null && pkg.fingerprint != null
                && !pkg.fingerprint.isEmpty()) {
            SandboxApiScanner cached = readCache(cacheFile,
                    pkg.fingerprint);
            if (cached != null) return cached;
        }
        SandboxApiScanner scanner = new SandboxApiScanner();
        for (File dex : pkg.dexFiles) {
            scanDex(dex, scanner);
        }
        if (cacheFile != null && pkg.fingerprint != null
                && !pkg.fingerprint.isEmpty()) {
            writeCache(cacheFile, pkg.fingerprint, scanner);
        }
        return scanner;
    }

    private static void scanDex(File dex, SandboxApiScanner scanner) {
        InputStream in = null;
        try {
            in = new FileInputStream(dex);
            byte[] buffer = new byte[65536];
            String tail = "";
            int read;
            while ((read = in.read(buffer)) > 0) {
                // Strings do dex são UTF-8/MUTF-8: varrer o texto
                // imprimível reconhece nomes de API e permissões.
                String text = tail + new String(buffer, 0, read,
                        "ISO-8859-1");
                Matcher matcher = PERMISSION_PATTERN.matcher(text);
                while (matcher.find()) {
                    scanner.permissions.add(matcher.group());
                }
                for (String call : KNOWN_CALLS) {
                    if (text.contains(call)) scanner.calls.add(call);
                }
                tail = text.length() > OVERLAP
                        ? text.substring(text.length() - OVERLAP)
                        : text;
            }
        } catch (Exception ignored) {
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) {}
            }
        }
    }

    private static SandboxApiScanner readCache(File cacheFile,
                                               String fingerprint) {
        if (!cacheFile.isFile()) return null;
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader(cacheFile));
            String first = reader.readLine();
            if (!fingerprint.equals(first)) return null;
            SandboxApiScanner scanner = new SandboxApiScanner();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("P ")) {
                    scanner.permissions.add(line.substring(2));
                } else if (line.startsWith("C ")) {
                    scanner.calls.add(line.substring(2));
                }
            }
            return scanner;
        } catch (Exception e) {
            return null;
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Exception ignored) {}
            }
        }
    }

    private static void writeCache(File cacheFile, String fingerprint,
                                   SandboxApiScanner scanner) {
        FileWriter writer = null;
        try {
            if (cacheFile.getParentFile() != null) {
                cacheFile.getParentFile().mkdirs();
            }
            writer = new FileWriter(cacheFile);
            writer.write(fingerprint + "\n");
            for (String p : scanner.permissions) {
                writer.write("P " + p + "\n");
            }
            for (String c : scanner.calls) {
                writer.write("C " + c + "\n");
            }
        } catch (Exception ignored) {
        } finally {
            if (writer != null) {
                try { writer.close(); } catch (Exception ignored) {}
            }
        }
    }

    public String summary() {
        return permissions.size() + " permissão(ões) reconhecida(s), "
                + calls.size() + " chamada(s) de API detectada(s)";
    }
}
