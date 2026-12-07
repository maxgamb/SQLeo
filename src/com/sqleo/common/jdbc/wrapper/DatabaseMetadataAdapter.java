/*
 * SQLeo community fork: MySQL/MariaDB metadata compatibility.
 * Distributed under GPL version 2 or (at your option) any later version.
 */
package com.sqleo.common.jdbc.wrapper;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.sql.rowset.CachedRowSet;
import javax.sql.rowset.RowSetMetaDataImpl;
import javax.sql.rowset.RowSetProvider;

/**
 * Presents MySQL/MariaDB databases as schemas to SQLeo, without changing
 * driver internals, connection URLs, or the database selected on the server.
 * Other database products retain their original JDBC metadata.
 */
public final class DatabaseMetadataAdapter implements InvocationHandler {
    private static final List<String> SCHEMA_METHODS = Arrays.asList(
        "getTables", "getColumns", "getPrimaryKeys", "getImportedKeys",
        "getExportedKeys", "getIndexInfo", "getBestRowIdentifier",
        "getVersionColumns", "getColumnPrivileges", "getTablePrivileges",
        "getProcedures", "getProcedureColumns", "getFunctions",
        "getFunctionColumns", "getUDTs", "getSuperTypes", "getSuperTables",
        "getAttributes", "getPseudoColumns");
    private final DatabaseMetaData delegate;
    private final Connection owner;
    private final boolean catalogMode;

    private DatabaseMetadataAdapter(DatabaseMetaData delegate, Connection owner,
            boolean catalogMode) {
        this.delegate = delegate;
        this.owner = owner;
        this.catalogMode = catalogMode;
    }

    public static DatabaseMetaData create(DatabaseMetaData delegate, Connection owner)
            throws SQLException {
        String product = delegate.getDatabaseProductName();
        if (product == null || (!product.toLowerCase(Locale.ROOT).contains("mysql")
                && !product.toLowerCase(Locale.ROOT).contains("mariadb"))) {
            return delegate;
        }
        // Some MariaDB versions return schemas while reporting schema support false.
        boolean hasSchemas = false;
        try (ResultSet schemas = delegate.getSchemas()) {
            while (schemas.next()) {
                if (schemas.getString(1) != null) {
                    hasSchemas = true;
                    break;
                }
            }
        } catch (SQLFeatureNotSupportedException unavailable) {
            // Older JDBC drivers may not implement getSchemas at all.
        }
        return (DatabaseMetaData) Proxy.newProxyInstance(
            DatabaseMetadataAdapter.class.getClassLoader(),
            new Class<?>[] {DatabaseMetaData.class},
            new DatabaseMetadataAdapter(delegate, owner, !hasSchemas));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String name = method.getName();
        if (name.equals("getConnection")) return owner;
        if (name.equals("supportsSchemasInTableDefinitions")) return true;
        if (name.equals("getSchemas") && catalogMode) {
            return schemasFromCatalogs(args);
        }
        Object[] translated = args == null ? null : args.clone();
        if (catalogMode && translated != null) {
            if (SCHEMA_METHODS.contains(name)) {
                // The selected SQLeo schema takes priority over the URL's database.
                if (translated[1] != null) translated[0] = translated[1];
                translated[1] = null;
            } else if (name.equals("getCrossReference")) {
                if (translated[1] != null) translated[0] = translated[1];
                if (translated[4] != null) translated[3] = translated[4];
                translated[1] = null;
                translated[4] = null;
            }
        }
        Object result;
        try {
            result = method.invoke(delegate, translated);
        } catch (InvocationTargetException e) {
            // Preserve SQLException and SQLState instead of leaking reflection errors.
            throw e.getCause();
        }
        if (catalogMode && result instanceof ResultSet
                && (SCHEMA_METHODS.contains(name) || name.equals("getCrossReference"))) {
            return moveCatalogsToSchemas((ResultSet) result);
        }
        return result;
    }

    private ResultSet schemasFromCatalogs(Object[] args) throws SQLException {
        CachedRowSet rows = RowSetProvider.newFactory().createCachedRowSet();
        RowSetMetaDataImpl meta = new RowSetMetaDataImpl();
        meta.setColumnCount(2);
        meta.setColumnName(1, "TABLE_SCHEM");
        meta.setColumnLabel(1, "TABLE_SCHEM");
        meta.setColumnType(1, java.sql.Types.VARCHAR);
        meta.setColumnName(2, "TABLE_CATALOG");
        meta.setColumnLabel(2, "TABLE_CATALOG");
        meta.setColumnType(2, java.sql.Types.VARCHAR);
        rows.setMetaData(meta);
        String catalog = args == null ? null : (String) args[0];
        String pattern = args == null ? null : (String) args[1];
        try (ResultSet catalogs = delegate.getCatalogs()) {
            while (catalogs.next()) {
                String value = catalogs.getString(1);
                // In the normalized model the database is a schema, with no catalog.
                if (value == null || (catalog != null && !catalog.isEmpty())
                        || !matches(value, pattern)) continue;
                rows.moveToInsertRow();
                rows.updateString(1, value);
                rows.updateNull(2);
                rows.insertRow();
                rows.moveToCurrentRow();
            }
        }
        rows.beforeFirst();
        return rows;
    }

    private boolean matches(String value, String pattern) throws SQLException {
        if (pattern == null) return true;
        String escape = delegate.getSearchStringEscape();
        char escapeChar = escape == null || escape.isEmpty() ? '\\' : escape.charAt(0);
        StringBuilder regex = new StringBuilder();
        boolean escaped = false;
        for (char c : pattern.toCharArray()) {
            if (!escaped && c == escapeChar) { escaped = true; continue; }
            if (!escaped && c == '%') regex.append(".*");
            else if (!escaped && c == '_') regex.append('.');
            else regex.append(java.util.regex.Pattern.quote(String.valueOf(c)));
            escaped = false;
        }
        if (escaped) regex.append(java.util.regex.Pattern.quote(String.valueOf(escapeChar)));
        return value.matches(regex.toString());
    }

    private ResultSet moveCatalogsToSchemas(ResultSet source) throws SQLException {
        // Only metadata is materialized; SQL query result sets are never intercepted.
        CachedRowSet rows = RowSetProvider.newFactory().createCachedRowSet();
        try (ResultSet input = source) { rows.populate(input); }
        ResultSetMetaData meta = rows.getMetaData();
        Map<String, Integer> positions = new HashMap<String, Integer>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            positions.put(meta.getColumnLabel(i).toUpperCase(Locale.ROOT), i);
        }
        List<int[]> pairs = new ArrayList<int[]>();
        for (Map.Entry<String, Integer> column : positions.entrySet()) {
            String key = column.getKey();
            String catalog = key.endsWith("_SCHEM")
                ? key.substring(0, key.length() - 6) + "_CAT"
                : key.endsWith("_SCHEMA")
                    ? key.substring(0, key.length() - 7) + "_CATALOG" : null;
            if (catalog != null && positions.containsKey(catalog)) {
                pairs.add(new int[] {column.getValue(), positions.get(catalog)});
            }
        }
        rows.setReadOnly(false);
        rows.beforeFirst();
        while (rows.next()) {
            for (int[] pair : pairs) {
                rows.updateObject(pair[0], rows.getObject(pair[1]));
                rows.updateNull(pair[1]);
            }
            if (!pairs.isEmpty()) rows.updateRow();
        }
        rows.beforeFirst();
        return rows;
    }
}
