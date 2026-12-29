
package org.sqlite;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * Substituto do sqlite-jdbc desktop (cuja .so nao carrega
 * no Android) para annotation processors como o Room:
 * conexao JDBC sobre o SQLite do proprio Android.
 */
public class JDBC implements Driver {
    public static final String PREFIX = "jdbc:sqlite:";

    public static boolean isValidURL(String url) {
        return url != null && url.startsWith(PREFIX);
    }

    static String extractAddress(String url) {
        return isValidURL(url) ? url.substring(PREFIX.length()) : url;
    }

    static {
        try {
            DriverManager.registerDriver(new JDBC());
        } catch (SQLException ignored) {
        }
    }

    public static SQLiteConnection createConnection(String url,
            Properties info) throws SQLException {
        return new SQLiteConnection();
    }

    public SQLiteConnection connect(String url, Properties info)
            throws SQLException {
        if (!acceptsURL(url)) return null;
        return new SQLiteConnection();
    }

    public boolean acceptsURL(String url) {
        return url != null && url.startsWith("jdbc:sqlite:");
    }

    public DriverPropertyInfo[] getPropertyInfo(String url,
            Properties info) {
        return new DriverPropertyInfo[0];
    }

    public int getMajorVersion() { return 3; }
    public int getMinorVersion() { return 36; }
    public boolean jdbcCompliant() { return false; }

    public Logger getParentLogger()
            throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException();
    }
}
