package com.opus.engine;

import android.content.pm.PackageInstaller;

import java.util.Locale;

/**
 * Classifica falha de instalacao (pm/Shizuku ou sessao do
 * Android) pra decidir fallback e proximo passo sem loop:
 * erro do pacote repete igual no instalador nativo, erro do
 * canal (Shizuku/binder/transitorio) merece fallback.
 */
public final class InstallFailure {

    public enum Kind {
        TRANSIENT, SHIZUKU_UNAVAILABLE, PERMISSION,
        SIGNATURE, DOWNGRADE, CONFLICT, INCOMPATIBLE,
        INVALID_APK, STORAGE, BLOCKED, CANCELLED, UNKNOWN
    }

    private InstallFailure() {}

    public static Kind classify(String message) {
        if (message == null) return Kind.UNKNOWN;
        String m = message.toUpperCase(Locale.US);
        if (contains(m, "INSTALL_FAILED_UPDATE_INCOMPATIBLE",
                "SIGNATURES DO NOT MATCH", "SIGNATURE MISMATCH",
                "INCONSISTENT_CERTIFICATES")) {
            return Kind.SIGNATURE;
        }
        if (contains(m, "INSTALL_FAILED_VERSION_DOWNGRADE",
                "DOWNGRADE")) {
            return Kind.DOWNGRADE;
        }
        if (contains(m, "INSTALL_FAILED_CONFLICTING_PROVIDER",
                "INSTALL_FAILED_DUPLICATE_PERMISSION",
                "INSTALL_FAILED_DUPLICATE_PACKAGE",
                "INSTALL_FAILED_REPLACE_COULDNT_DELETE",
                "INSTALL_PARSE_FAILED_MANIFEST_MALFORMED")) {
            return Kind.CONFLICT;
        }
        if (contains(m, "INSTALL_FAILED_NO_MATCHING_ABIS",
                "INSTALL_FAILED_MISSING_SHARED_LIBRARY",
                "INSTALL_FAILED_OLDER_SDK",
                "INSTALL_FAILED_NEWER_SDK",
                "INSTALL_FAILED_MISSING_SPLIT",
                "INSTALL_FAILED_TEST_ONLY",
                "INSTALL_FAILED_CPU_ABI_INCOMPATIBLE")) {
            return Kind.INCOMPATIBLE;
        }
        if (contains(m, "INSTALL_FAILED_INSUFFICIENT_STORAGE",
                "NO SPACE LEFT", "NOT ENOUGH SPACE")) {
            return Kind.STORAGE;
        }
        if (contains(m, "INSTALL_FAILED_INVALID_APK",
                "INSTALL_PARSE_FAILED", "FAILED TO PARSE",
                "NOT A VALID ZIP", "APK NÃO ENCONTRADO",
                "APK NAO ENCONTRADO", "NO SUCH FILE")) {
            return Kind.INVALID_APK;
        }
        if (contains(m, "INSTALL_FAILED_USER_RESTRICTED",
                "INSTALL_FAILED_BLOCKED", "BLOCKED BY",
                "INSTALL_CANCELED_BY_USER", "CANCELLED",
                "CANCELED")) {
            return m.contains("CANCEL")
                    ? Kind.CANCELLED : Kind.BLOCKED;
        }
        if (contains(m, "SEM PERMISSÃO DO SHIZUKU",
                "SEM PERMISSAO DO SHIZUKU",
                "PERMISSION DENIAL", "SECURITYEXCEPTION",
                "NOT ALLOWED TO")) {
            return Kind.PERMISSION;
        }
        if (contains(m, "SHIZUKU NÃO ESTÁ RODANDO",
                "SHIZUKU NAO ESTA RODANDO",
                "SERVIÇO DO SHIZUKU", "SERVICO DO SHIZUKU",
                "BINDER", "DEADOBJECT", "REMOTEEXCEPTION",
                "SEM RESPOSTA DO SHIZUKU")) {
            return Kind.SHIZUKU_UNAVAILABLE;
        }
        if (contains(m, "INSTALL_FAILED_INTERNAL_ERROR",
                "BROKEN PIPE", "FAILURE CALLING SERVICE",
                "DEMOROU DEMAIS", "TIMED OUT", "TIMEOUT",
                "CONNECTION REFUSED", "TRY AGAIN")) {
            return Kind.TRANSIENT;
        }
        return Kind.UNKNOWN;
    }

    public static Kind classifySessionStatus(int status,
                                             String message) {
        if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            return Kind.CANCELLED;
        }
        if (status == PackageInstaller.STATUS_FAILURE_BLOCKED) {
            return Kind.BLOCKED;
        }
        if (status == PackageInstaller.STATUS_FAILURE_CONFLICT) {
            Kind byMessage = classify(message);
            return byMessage == Kind.UNKNOWN
                    ? Kind.CONFLICT : byMessage;
        }
        if (status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
            return Kind.INCOMPATIBLE;
        }
        if (status == PackageInstaller.STATUS_FAILURE_INVALID) {
            return Kind.INVALID_APK;
        }
        if (status == PackageInstaller.STATUS_FAILURE_STORAGE) {
            return Kind.STORAGE;
        }
        return classify(message);
    }

    /** Fallback pro instalador nativo tem chance real. */
    public static boolean fallbackUseful(Kind kind) {
        return kind == Kind.TRANSIENT
                || kind == Kind.SHIZUKU_UNAVAILABLE
                || kind == Kind.PERMISSION
                || kind == Kind.UNKNOWN;
    }

    private static boolean contains(String text, String... needles) {
        for (String needle : needles) {
            if (text.contains(needle)) return true;
        }
        return false;
    }
}
