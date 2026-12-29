package com.opus.engine;

import android.content.Context;

import java.io.File;

/**
 * Canonical preview/sandbox keys, shared by the IDE UI and the
 * MCP tools. The sandbox key is the first 16 bytes of the
 * SHA-256 of the absolute project path, hex encoded (32 chars).
 * The old 32-bit hashCode key collided between projects and
 * mixed storage/prefs/permissions; it only survives as the
 * legacy key for one-time migration.
 */
public final class PreviewKeys {

    private PreviewKeys() {}

    public static String sandboxKey(String projectPath) {
        String path = projectPath == null ? "" : projectPath;
        try {
            java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(path.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                hex.append(String.format("%02x", hash[i] & 0xff));
            }
            return hex.toString();
        } catch (Exception e) {
            return String.valueOf(path.hashCode());
        }
    }

    public static String sandboxKey(File projectDir) {
        return sandboxKey(projectDir == null
                ? "" : projectDir.getAbsolutePath());
    }

    /** Pre-SHA-256 key (32-bit hashCode), migration only. */
    public static String legacyKey(String projectPath) {
        return String.valueOf(
                (projectPath == null ? "" : projectPath).hashCode());
    }

    /**
     * Returns the SHA-256 key, migrating the legacy sandbox
     * folder when it exists and the new one does not yet.
     */
    public static String sandboxKeyMigrating(Context ctx,
                                             String projectPath) {
        String key = sandboxKey(projectPath);
        if (ctx != null) {
            try {
                File root = new File(ctx.getFilesDir(), "sandbox");
                File oldDir = new File(root, legacyKey(projectPath));
                File newDir = new File(root, key);
                if (oldDir.isDirectory() && !newDir.exists()) {
                    oldDir.renameTo(newDir);
                }
            } catch (Throwable ignored) {}
        }
        return key;
    }
}
