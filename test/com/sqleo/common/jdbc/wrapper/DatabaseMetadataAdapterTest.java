package com.sqleo.common.jdbc.wrapper;

import static org.junit.Assert.*;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import javax.sql.rowset.*;
import org.junit.Before;
import org.junit.Test;
import com.sqleo.common.jdbc.ConnectionAssistant;
import com.sqleo.environment.Preferences;
import com.sqleo.environment.ctrl.define.TableMetaData;

public class DatabaseMetadataAdapterTest {
    private Fixture fixture;
    @Before public void init() {
        fixture = new Fixture();
        Preferences.loadDefaults();
        Preferences.set("application.autoCommit", false);
    }

    @Test public void otherProductsAreUnchanged() throws Exception {
        fixture.product = "PostgreSQL";
        assertSame(fixture.metadata, DatabaseMetadataAdapter.create(fixture.metadata, fixture.connection));
        assertEquals(0, fixture.schemaCalls);
    }
    @Test public void catalogDatabasesBecomeSchemasEvenWithFalseSupportFlag() throws Exception {
        DatabaseMetaData m = fixture.adapt();
        assertTrue(m.supportsSchemasInTableDefinitions());
        assertSame(fixture.connection, m.getConnection());
        assertEquals(new HashSet<String>(Arrays.asList("db_one", "db_two")), names(m.getSchemas()));
    }
    @Test public void nativeMariaDbSchemasWithFalseFlagAreRetained() throws Exception {
        fixture.nativeSchemas = true;
        fixture.product = "MariaDB";
        DatabaseMetaData m = fixture.adapt();
        assertTrue(m.supportsSchemasInTableDefinitions());
        assertEquals(2, names(m.getSchemas()).size());
        try (ResultSet r = m.getColumns(null, "db_two", "rates", "%")) {
            assertEquals(3, count(r));
        }
        assertArrayEquals(new Object[] {null, "db_two", "rates", "%"}, fixture.lastArgs);
    }
    @Test public void selectionOverridesUrlDatabaseAndDoesNotMergeColumns() throws Exception {
        try (ResultSet r = fixture.adapt().getColumns("db_one", "db_two", "rates", "%")) {
            assertTrue(r.next());
            assertEquals("db_two", r.getString("TABLE_SCHEM"));
            assertEquals("db_two", r.getString(2));
            assertNull(r.getString("TABLE_CAT"));
            assertEquals(3, 1 + count(r));
        }
        assertArrayEquals(new Object[] {"db_two", null, "rates", "%"}, fixture.lastArgs);
    }
    @Test public void tablesPreserveTheirDatabaseIdentity() throws Exception {
        try (ResultSet r = fixture.adapt().getTables(null, null, "%", null)) {
            Set<String> schemas = new HashSet<String>();
            while (r.next()) schemas.add(r.getString("TABLE_SCHEM"));
            assertEquals(new HashSet<String>(Arrays.asList("db_one", "db_two")), schemas);
        }
    }
    @Test public void selectedTableListIsFiltered() throws Exception {
        try (ResultSet r = fixture.adapt().getTables(null, "db_one", "%", null)) {
            assertEquals(1, count(r));
        }
        assertEquals("db_one", fixture.lastArgs[0]);
        assertNull(fixture.lastArgs[1]);
    }
    @Test public void primaryKeysUseSelectedDatabase() throws Exception {
        try (ResultSet r = fixture.adapt().getPrimaryKeys("db_one", "db_two", "rates")) {
            assertTrue(r.next());
            assertEquals("db_two", r.getString(2));
        }
        assertArrayEquals(new Object[] {"db_two", null, "rates"}, fixture.lastArgs);
    }
    @Test public void importedAndExportedKeysKeepBothSchemaIdentities() throws Exception {
        DatabaseMetaData m = fixture.adapt();
        for (ResultSet r : Arrays.asList(m.getImportedKeys(null, "db_one", "rates"),
                m.getExportedKeys(null, "db_two", "rates"))) {
            try (ResultSet close = r) {
                assertTrue(r.next());
                assertEquals("db_one", r.getString("PKTABLE_SCHEM"));
                assertEquals("db_two", r.getString("FKTABLE_SCHEM"));
                assertNull(r.getString("PKTABLE_CAT"));
                assertNull(r.getString("FKTABLE_CAT"));
            }
        }
    }
    @Test public void crossReferenceTranslatesBothDatabases() throws Exception {
        try (ResultSet r = fixture.adapt().getCrossReference("wrong", "db_one", "parent",
                "wrong", "db_two", "child")) { assertEquals(1, count(r)); }
        assertArrayEquals(new Object[] {"db_one", null, "parent", "db_two", null, "child"}, fixture.lastArgs);
    }
    @Test public void indexLookupUsesSelectedDatabase() throws Exception {
        try (ResultSet r = fixture.adapt().getIndexInfo(null, "db_two", "rates", false, false)) {
            assertTrue(r.next()); assertEquals("db_two", r.getString(2));
        }
        assertEquals("db_two", fixture.lastArgs[0]);
    }
    @Test public void schemaPatternsSupportEscapedUnderscores() throws Exception {
        assertEquals(Collections.singleton("db_one"), names(fixture.adapt().getSchemas(null, "db\\_one")));
        assertEquals(2, names(fixture.adapt().getSchemas(null, "db_%")).size());
        assertTrue(names(fixture.adapt().getSchemas("not_a_catalog", "%")).isEmpty());
    }
    @Test public void nullCatalogNamesAreIgnored() throws Exception {
        fixture.nullCatalog = true;
        assertEquals(2, names(fixture.adapt().getSchemas()).size());
    }
    @Test public void unsupportedSchemasFallBackToCatalogs() throws Exception {
        fixture.unsupportedSchemas = true;
        assertEquals(2, names(fixture.adapt().getSchemas()).size());
    }
    @Test public void sqlErrorsKeepTheirSqlState() throws Exception {
        DatabaseMetaData m = fixture.adapt(); fixture.failColumns = true;
        try { m.getColumns(null, "db_one", "rates", "%"); fail("Expected SQLException"); }
        catch (SQLException expected) { assertEquals("42000", expected.getSQLState()); }
    }
    @Test public void sqleoHandlerAndTableMetadataUseTheAdapter() throws Exception {
        Driver driver = proxy(Driver.class, (p, m, a) -> m.getName().equals("connect") ? fixture.connection : defaultValue(m));
        ConnectionAssistant.declare("test-driver", driver);
        com.sqleo.common.jdbc.ConnectionHandler h = ConnectionAssistant.open("test-driver", "test-handler", "jdbc:test:", null, null, true);
        try {
            assertEquals(2, h.getArrayList("$schema_names").size());
            TableMetaData table = new TableMetaData("test-handler", "db_two", "rates");
            assertEquals(3, table.getColumns().size());
            assertEquals("db_two", table.getColumnProperty(0, TableMetaData.IDX_COL_TABLE_SCHEM));
        } finally { h.close(); ConnectionAssistant.removeHandler("test-handler"); }
    }

    private static Set<String> names(ResultSet r) throws Exception {
        try (ResultSet close = r) { Set<String> s = new HashSet<String>(); while (r.next()) s.add(r.getString(1)); return s; }
    }
    private static int count(ResultSet r) throws SQLException { int n = 0; while (r.next()) n++; return n; }
    private static Object defaultValue(Method method) {
        Class<?> t = method.getReturnType();
        if (t == boolean.class) return false;
        if (t == int.class) return 0;
        if (t == long.class) return 0L;
        return null;
    }
    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler);
    }
    private static CachedRowSet rows(String[] labels, Object[]... values) throws SQLException {
        CachedRowSet rows = RowSetProvider.newFactory().createCachedRowSet();
        RowSetMetaDataImpl m = new RowSetMetaDataImpl(); m.setColumnCount(labels.length);
        for (int i = 0; i < labels.length; i++) {
            m.setColumnName(i + 1, labels[i]); m.setColumnLabel(i + 1, labels[i]); m.setColumnType(i + 1, Types.VARCHAR);
        }
        rows.setMetaData(m);
        for (Object[] value : values) {
            rows.moveToInsertRow();
            for (int i = 0; i < labels.length; i++) rows.updateObject(i + 1, value[i]);
            rows.insertRow(); rows.moveToCurrentRow();
        }
        rows.beforeFirst(); return rows;
    }
    private static class Fixture implements InvocationHandler {
        String product = "MySQL";
        boolean nativeSchemas, nullCatalog, failColumns, unsupportedSchemas;
        int schemaCalls;
        Object[] lastArgs;
        final DatabaseMetaData metadata = proxy(DatabaseMetaData.class, this);
        final Connection connection = proxy(Connection.class, (p, m, a) -> {
            if (m.getName().equals("getMetaData")) return metadata;
            if (m.getName().equals("getCatalog")) return "db_one";
            return defaultValue(m);
        });
        DatabaseMetaData adapt() throws SQLException { return DatabaseMetadataAdapter.create(metadata, connection); }
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String n = method.getName();
            if (n.equals("getDatabaseProductName")) return product;
            if (n.equals("getDriverName")) return "fixture";
            if (n.equals("getDriverVersion") || n.equals("getDatabaseProductVersion")) return "test";
            if (n.equals("getIdentifierQuoteString")) return "`";
            if (n.equals("getSearchStringEscape")) return "\\";
            if (n.equals("getConnection")) return connection;
            if (n.equals("getSchemas")) {
                schemaCalls++;
                if (unsupportedSchemas) throw new SQLFeatureNotSupportedException();
                return nativeSchemas ? rows(new String[] {"TABLE_SCHEM"}, new Object[] {"db_one"}, new Object[] {"db_two"}) : rows(new String[] {"TABLE_SCHEM"});
            }
            if (n.equals("getCatalogs")) {
                return nullCatalog ? rows(new String[] {"TABLE_CAT"}, new Object[] {"db_one"}, new Object[] {null}, new Object[] {"db_two"})
                    : rows(new String[] {"TABLE_CAT"}, new Object[] {"db_one"}, new Object[] {"db_two"});
            }
            if (n.equals("getTableTypes")) return rows(new String[] {"TABLE_TYPE"}, new Object[] {"TABLE"});
            if (n.equals("getTables") || n.equals("getColumns") || n.equals("getPrimaryKeys") || n.equals("getIndexInfo")) {
                lastArgs = args.clone();
                if (n.equals("getColumns") && failColumns) throw new SQLException("metadata unavailable", "42000");
                String selected = (String) args[nativeSchemas ? 1 : 0];
                List<Object[]> data = new ArrayList<Object[]>();
                for (String db : Arrays.asList("db_one", "db_two")) {
                    if (selected != null && !selected.equals(db)) continue;
                    int count = n.equals("getColumns") ? (db.equals("db_one") ? 2 : 3) : 1;
                    for (int i = 0; i < count; i++) data.add(new Object[] {nativeSchemas ? null : db, nativeSchemas ? db : null, "rates", "column" + i});
                }
                return rows(new String[] {"TABLE_CAT", "TABLE_SCHEM", "TABLE_NAME", "COLUMN_NAME"}, data.toArray(new Object[0][]));
            }
            if (n.equals("getImportedKeys") || n.equals("getExportedKeys") || n.equals("getCrossReference")) {
                lastArgs = args.clone();
                return rows(new String[] {"PKTABLE_CAT", "PKTABLE_SCHEM", "PKTABLE_NAME", "PKCOLUMN_NAME", "FKTABLE_CAT", "FKTABLE_SCHEM", "FKTABLE_NAME", "FKCOLUMN_NAME"},
                    new Object[] {"db_one", null, "parent", "id", "db_two", null, "child", "parent_id"});
            }
            return defaultValue(method);
        }
    }
}
