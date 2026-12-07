package com.sqleo.integration;

import java.io.FileInputStream;
import java.sql.*;
import java.util.*;
import com.sqleo.common.jdbc.*;
import com.sqleo.environment.Preferences;
import com.sqleo.environment.ctrl.define.TableMetaData;

/** Opt-in checks against the disposable fixture, never a user's saved connection. */
public final class MariaDbIntegration {
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        Properties config = new Properties();
        try (FileInputStream in = new FileInputStream(args[0])) { config.load(in); }
        String driverClass = args.length > 1 ? args[1] : "org.mariadb.jdbc.Driver";
        String query = args.length > 2 ? args[2] : "";
        boolean mysql = driverClass.equals("com.mysql.cj.jdbc.Driver");
        String url = (mysql ? "jdbc:mysql://" : "jdbc:mariadb://")
            + config.getProperty("host") + ":" + config.getProperty("port") + "/" + query;
        Preferences.loadDefaults();
        Preferences.set("application.autoCommit", false);
        Driver driver = (Driver) Class.forName(driverClass).getDeclaredConstructor().newInstance();
        ConnectionAssistant.declare("integration-driver", driver);
        ConnectionHandler handler = ConnectionAssistant.open("integration-driver", "integration",
            url, config.getProperty("user"), config.getProperty("password"), true);
        try {
            Connection connection = handler.get();
            connection.setReadOnly(true);
            DatabaseMetaData metadata = connection.getMetaData();
            require(metadata.getDatabaseProductVersion().contains("MariaDB"), "Expected isolated MariaDB server");
            List<?> schemas = handler.getArrayList("$schema_names");
            require(schemas.contains("sqleo_it_alpha") && schemas.contains("sqleo_it_beta"), "Database selector missing fixture schemas");
            checkTable(connection, "sqleo_it_alpha", 3, "alpha_value", "beta_value");
            checkTable(connection, "sqleo_it_beta", 4, "beta_value", "alpha_value");
            TableMetaData beta = new TableMetaData("integration", "sqleo_it_beta", "rates");
            require(beta.getPrimaryKeys().size() == 1, "Expected one primary key");
            require("sqleo_it_beta".equals(beta.getPrimaryKeyProperty(0, TableMetaData.IDX_PK_TABLE_SCHEM)), "Primary key schema lost");
            require(beta.getImportedKeys().size() == 1, "Expected cross-database imported key");
            require("sqleo_it_alpha".equals(beta.getImportedKeyProperty(0, TableMetaData.IDX_REL_PKTABLE_SCHEM)), "Parent schema lost");
            require("sqleo_it_beta".equals(beta.getImportedKeyProperty(0, TableMetaData.IDX_REL_FKTABLE_SCHEM)), "Child schema lost");
            TableMetaData alpha = new TableMetaData("integration", "sqleo_it_alpha", "rates");
            require(alpha.getExportedKeys().size() == 2, "Expected local and cross-database exported keys");
            // MariaDB may hide REFERENTIAL_CONSTRAINTS from a SELECT-only account.
            // Preserve the driver's visibility; do not silently grant DDL privileges.
            int expectedReferences = rawReferenceCount(driver, url, config);
            int references = 0;
            try (ResultSet keys = metadata.getCrossReference(null, "sqleo_it_alpha", "rates", null, "sqleo_it_beta", "rates")) {
                while (keys.next()) {
                    references++;
                    require("sqleo_it_alpha".equals(keys.getString("PKTABLE_SCHEM")), "Cross-reference parent schema wrong");
                    require("sqleo_it_beta".equals(keys.getString("FKTABLE_SCHEM")), "Cross-reference child schema wrong");
                }
            }
            require(references == expectedReferences, "Adapter changed cross-reference visibility");
            if (references == 0) System.out.println("NOTE: raw driver exposes no cross-reference rows to this SELECT-only user; imported/exported keys verified separately.");
            try (ResultSet indexes = metadata.getIndexInfo(null, "sqleo_it_beta", "rates", false, false)) {
                boolean primary = false;
                while (indexes.next()) {
                    require("sqleo_it_beta".equals(indexes.getString("TABLE_SCHEM")), "Index schema wrong");
                    if ("PRIMARY".equals(indexes.getString("INDEX_NAME"))) primary = true;
                }
                require(primary, "Primary index missing");
            }
            connection.rollback();
            System.out.println("PASS server=" + metadata.getDatabaseProductVersion()
                + " driver=" + metadata.getDriverVersion() + " mode=" + (query.isEmpty() ? "default" : query)
                + ": selector, separate columns, generated SQL, PK, local/cross-database FK, indexes");
        } finally {
            handler.close();
            ConnectionAssistant.removeHandler("integration");
        }
    }
    private static int rawReferenceCount(Driver driver, String url, Properties config) throws Exception {
        Properties credentials = new Properties();
        credentials.setProperty("user", config.getProperty("user"));
        credentials.setProperty("password", config.getProperty("password"));
        try (Connection raw = driver.connect(url, credentials)) {
            raw.setReadOnly(true);
            DatabaseMetaData metadata = raw.getMetaData();
            boolean schemaMode;
            try (ResultSet schemas = metadata.getSchemas()) { schemaMode = schemas.next(); }
            try (ResultSet references = metadata.getCrossReference(
                    schemaMode ? null : "sqleo_it_alpha", schemaMode ? "sqleo_it_alpha" : null, "rates",
                    schemaMode ? null : "sqleo_it_beta", schemaMode ? "sqleo_it_beta" : null, "rates")) {
                int count = 0;
                while (references.next()) count++;
                return count;
            }
        }
    }
    private static void checkTable(Connection connection, String schema, int expected,
            String included, String excluded) throws Exception {
        TableMetaData table = new TableMetaData("integration", schema, "rates");
        Set<String> columns = new HashSet<String>();
        for (int i = 0; i < table.getColumns().size(); i++) {
            columns.add(table.getColumnProperty(i, TableMetaData.IDX_COL_COLUMN_NAME));
            require(schema.equals(table.getColumnProperty(i, TableMetaData.IDX_COL_TABLE_SCHEM)), "Column schema lost");
        }
        require(table.getColumns().size() == expected && columns.size() == expected, "Same-named table columns merged");
        require(columns.contains(included) && !columns.contains(excluded), "Columns came from another database");
        String sql = table.createQueryModel().toString();
        try (PreparedStatement p = connection.prepareStatement(sql + " LIMIT 0"); ResultSet result = p.executeQuery()) {
            require(result.getMetaData().getColumnCount() == expected, "Generated SELECT has wrong columns");
            require(!result.next(), "LIMIT 0 unexpectedly returned data");
        }
    }
}
