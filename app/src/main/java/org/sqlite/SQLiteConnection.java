
package org.sqlite;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Array;
import java.sql.Blob;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.NClob;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLClientInfoException;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.SQLWarning;
import java.sql.SQLXML;
import java.sql.Savepoint;
import java.sql.Statement;
import java.sql.Struct;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executor;

/**
 * Conexao JDBC minima sobre SQLiteDatabase em memoria,
 * suficiente para validacao de queries de processors
 * (Room DatabaseVerifier): DDL, prepared statements com
 * bind posicional, ResultSet e metadados de coluna.
 */
public class SQLiteConnection implements Connection {
    private final SQLiteDatabase db =
            SQLiteDatabase.create(null);
    private boolean closed;
    private boolean autoCommit = true;

    // ---------- execucao ----------
    private Cursor query(String sql, Object[] args) {
        String[] bind = new String[args.length];
        for (int i = 0; i < args.length; i++) {
            bind[i] = args[i] == null ? null
                    : String.valueOf(args[i]);
        }
        return db.rawQuery(sql, bind);
    }

    private void exec(String sql, Object[] args) {
        db.execSQL(sql, args);
    }

    private boolean isQuery(String sql) {
        String s = sql.trim().toLowerCase();
        return s.startsWith("select") || s.startsWith("pragma")
                || s.startsWith("with") || s.startsWith("explain");
    }

    private Statement statementProxy(final String fixedSql) {
        final Object[] binds = new Object[64];
        final Object[] lastResultSet = new Object[1];
        InvocationHandler handler = new InvocationHandler() {
            public Object invoke(Object proxy, Method method,
                    Object[] args) throws Throwable {
                String name = method.getName();
                if (name.startsWith("set") && args != null
                        && args.length >= 2
                        && args[0] instanceof Integer) {
                    int index = (Integer) args[0];
                    if (index >= 1 && index <= binds.length) {
                        binds[index - 1] = args[1];
                    }
                    return null;
                }
                if (name.equals("executeQuery")) {
                    String sql = args != null && args.length > 0
                            ? (String) args[0] : fixedSql;
                    lastResultSet[0] =
                            resultSetProxy(query(sql, trim(binds)));
                    return lastResultSet[0];
                }
                if (name.equals("execute")
                        || name.equals("executeUpdate")
                        || name.equals("executeLargeUpdate")) {
                    String sql = args != null && args.length > 0
                            ? (String) args[0] : fixedSql;
                    if (isQuery(sql)) {
                        lastResultSet[0] = resultSetProxy(
                                query(sql, trim(binds)));
                        return name.equals("execute")
                                ? Boolean.TRUE : Integer.valueOf(0);
                    }
                    exec(sql, trim(binds));
                    lastResultSet[0] = null;
                    return name.equals("execute")
                            ? Boolean.FALSE : Integer.valueOf(0);
                }
                if (name.equals("getMetaData")) {
                    String sql = fixedSql;
                    if (sql == null) return null;
                    return metaDataProxy(
                            query(sql, trim(binds)));
                }
                if (name.equals("getConnection")) {
                    return SQLiteConnection.this;
                }
                if (name.equals("close")) return null;
                if (name.equals("isClosed")) return Boolean.FALSE;
                if (name.equals("getResultSet")) return lastResultSet[0];
                if (name.equals("getUpdateCount")) {
                    return Integer.valueOf(-1);
                }
                if (name.equals("getMoreResults")) {
                    return Boolean.FALSE;
                }
                return defaultValue(method.getReturnType());
            }
        };
        Class<?> iface = fixedSql == null
                ? Statement.class : PreparedStatement.class;
        return (Statement) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{iface}, handler);
    }

    private Object[] trim(Object[] binds) {
        int last = binds.length;
        while (last > 0 && binds[last - 1] == null) last--;
        Object[] out = new Object[last];
        System.arraycopy(binds, 0, out, 0, last);
        return out;
    }

    private ResultSet resultSetProxy(final Cursor cursor) {
        InvocationHandler handler = new InvocationHandler() {
            public Object invoke(Object proxy, Method method,
                    Object[] args) throws Throwable {
                String name = method.getName();
                if (name.equals("next")) {
                    return cursor.moveToNext();
                }
                if (name.equals("close")) {
                    cursor.close();
                    return null;
                }
                if (name.equals("isClosed")) {
                    return cursor.isClosed();
                }
                if (name.equals("getMetaData")) {
                    return metaDataProxy(cursor);
                }
                if (name.equals("findColumn")) {
                    return cursor.getColumnIndexOrThrow(
                            (String) args[0]) + 1;
                }
                if (name.equals("wasNull")) return Boolean.FALSE;
                if (name.startsWith("get") && args != null
                        && args.length >= 1) {
                    int column = args[0] instanceof Integer
                            ? (Integer) args[0] - 1
                            : cursor.getColumnIndexOrThrow(
                                    (String) args[0]);
                    if (cursor.isNull(column)) {
                        return defaultValue(
                                method.getReturnType());
                    }
                    if (name.equals("getString")
                            || name.equals("getObject")
                            || name.equals("getNString")) {
                        return cursor.getString(column);
                    }
                    if (name.equals("getInt")) {
                        return cursor.getInt(column);
                    }
                    if (name.equals("getLong")) {
                        return cursor.getLong(column);
                    }
                    if (name.equals("getDouble")) {
                        return cursor.getDouble(column);
                    }
                    if (name.equals("getFloat")) {
                        return cursor.getFloat(column);
                    }
                    if (name.equals("getShort")) {
                        return (short) cursor.getInt(column);
                    }
                    if (name.equals("getByte")) {
                        return (byte) cursor.getInt(column);
                    }
                    if (name.equals("getBoolean")) {
                        return cursor.getInt(column) != 0;
                    }
                    if (name.equals("getBytes")) {
                        return cursor.getBlob(column);
                    }
                }
                return defaultValue(method.getReturnType());
            }
        };
        return (ResultSet) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{ResultSet.class}, handler);
    }

    private Object metaDataProxy(final Cursor cursor) {
        InvocationHandler handler = new InvocationHandler() {
            public Object invoke(Object proxy, Method method,
                    Object[] args) {
                String name = method.getName();
                if (name.equals("getColumnCount")) {
                    return cursor.getColumnCount();
                }
                if (name.equals("getColumnName")
                        || name.equals("getColumnLabel")) {
                    return cursor.getColumnName(
                            (Integer) args[0] - 1);
                }
                if (name.equals("getColumnType")) {
                    return java.sql.Types.VARCHAR;
                }
                if (name.equals("getColumnTypeName")) {
                    return "TEXT";
                }
                if (name.equals("getColumnClassName")) {
                    return "java.lang.String";
                }
                if (name.equals("isNullable")) {
                    return java.sql.ResultSetMetaData
                            .columnNullableUnknown;
                }
                return defaultValue(method.getReturnType());
            }
        };
        return Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{java.sql.ResultSetMetaData.class},
                handler);
    }

    static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return Boolean.FALSE;
        if (type == char.class) return Character.valueOf('\0');
        if (type == byte.class) return Byte.valueOf((byte) 0);
        if (type == short.class) return Short.valueOf((short) 0);
        if (type == int.class) return Integer.valueOf(0);
        if (type == long.class) return Long.valueOf(0);
        if (type == float.class) return Float.valueOf(0);
        if (type == double.class) return Double.valueOf(0);
        return null;
    }

    // ---------- Connection ----------
    public Statement createStatement() {
        return statementProxy(null);
    }

    public Statement createStatement(int a, int b) {
        return statementProxy(null);
    }

    public Statement createStatement(int a, int b, int c) {
        return statementProxy(null);
    }

    public PreparedStatement prepareStatement(String sql) {
        return (PreparedStatement) statementProxy(sql);
    }

    public PreparedStatement prepareStatement(String sql, int a) {
        return (PreparedStatement) statementProxy(sql);
    }

    public PreparedStatement prepareStatement(String sql,
            int[] a) {
        return (PreparedStatement) statementProxy(sql);
    }

    public PreparedStatement prepareStatement(String sql,
            String[] a) {
        return (PreparedStatement) statementProxy(sql);
    }

    public PreparedStatement prepareStatement(String sql, int a,
            int b) {
        return (PreparedStatement) statementProxy(sql);
    }

    public PreparedStatement prepareStatement(String sql, int a,
            int b, int c) {
        return (PreparedStatement) statementProxy(sql);
    }

    public CallableStatement prepareCall(String sql)
            throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }

    public CallableStatement prepareCall(String sql, int a, int b)
            throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }

    public CallableStatement prepareCall(String sql, int a, int b,
            int c) throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }

    public String nativeSQL(String sql) { return sql; }
    public void setAutoCommit(boolean value) {
        autoCommit = value;
    }
    public boolean getAutoCommit() { return autoCommit; }
    public void commit() { }
    public void rollback() { }
    public void rollback(Savepoint savepoint) { }
    public void close() {
        closed = true;
        db.close();
    }
    public boolean isClosed() { return closed; }
    public DatabaseMetaData getMetaData() {
        InvocationHandler handler = new InvocationHandler() {
            public Object invoke(Object proxy, Method method,
                    Object[] args) {
                if (method.getName().equals(
                        "getDatabaseProductName")) {
                    return "SQLite";
                }
                if (method.getName().equals("getURL")) {
                    return "jdbc:sqlite::memory:";
                }
                return defaultValue(method.getReturnType());
            }
        };
        return (DatabaseMetaData) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{DatabaseMetaData.class}, handler);
    }
    public void setReadOnly(boolean readOnly) { }
    public boolean isReadOnly() { return false; }
    public void setCatalog(String catalog) { }
    public String getCatalog() { return null; }
    public void setTransactionIsolation(int level) { }
    public int getTransactionIsolation() {
        return Connection.TRANSACTION_SERIALIZABLE;
    }
    public SQLWarning getWarnings() { return null; }
    public void clearWarnings() { }
    public Map<String, Class<?>> getTypeMap() { return null; }
    public void setTypeMap(Map<String, Class<?>> map) { }
    public void setHoldability(int holdability) { }
    public int getHoldability() {
        return ResultSet.CLOSE_CURSORS_AT_COMMIT;
    }
    public Savepoint setSavepoint() throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }
    public Savepoint setSavepoint(String name)
            throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }
    public void releaseSavepoint(Savepoint savepoint) { }
    public Clob createClob() throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }
    public Blob createBlob() throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }
    public NClob createNClob() throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }
    public SQLXML createSQLXML() throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }
    public boolean isValid(int timeout) { return !closed; }
    public void setClientInfo(String name, String value) { }
    public void setClientInfo(Properties properties)
            throws SQLClientInfoException { }
    public String getClientInfo(String name) { return null; }
    public Properties getClientInfo() { return new Properties(); }
    public Array createArrayOf(String typeName, Object[] elements)
            throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }
    public Struct createStruct(String typeName, Object[] attributes)
            throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }
    public void setSchema(String schema) { }
    public String getSchema() { return null; }
    public void abort(Executor executor) { close(); }
    public void setNetworkTimeout(Executor executor, int ms) { }
    public int getNetworkTimeout() { return 0; }
    public <T> T unwrap(Class<T> iface) throws SQLException {
        if (iface.isInstance(this)) return iface.cast(this);
        throw new SQLException("not a wrapper for " + iface);
    }
    public boolean isWrapperFor(Class<?> iface) {
        return iface.isInstance(this);
    }
}
