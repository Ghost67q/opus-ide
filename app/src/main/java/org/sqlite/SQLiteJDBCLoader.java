package org.sqlite;

/**
 * Inicializacao do driver JDBC sobre o SQLite do Android:
 * nao ha biblioteca nativa para carregar (o banco e o do
 * sistema), entao initialize apenas confirma o suporte.
 */
public final class SQLiteJDBCLoader {
    private SQLiteJDBCLoader() {
    }

    public static synchronized boolean initialize() {
        return true;
    }

    public static boolean isNativeMode() {
        return false;
    }

    public static int getMajorVersion() { return 3; }
    public static int getMinorVersion() { return 46; }
    public static String getVersion() { return "3.46.1.3"; }
}
