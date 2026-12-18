package com.tradeswift.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import org.duckdb.DuckDBDriver;

/** Local scalar Parquet tables shared by CKAN ingestion, readback and HTTP preview. */
public final class Parquet {
    private Parquet() {}

    public record Table(List<String> columns, List<List<Object>> rows) {}

    private static Connection open() throws SQLException {
        Properties properties = new Properties();
        properties.setProperty("threads", "2");
        return new DuckDBDriver().connect("jdbc:duckdb:", properties);
    }

    public static Table read(Path path, Integer limit) throws IOException {
        Path local = path.toRealPath();
        if (!Files.isRegularFile(local) || local.toString().chars().anyMatch(ch -> "*?[]".indexOf(ch) >= 0))
            throw new IOException("expected one local Parquet file");
        String sql = "SELECT * FROM read_parquet(?, hive_partitioning=false)" + (limit == null ? "" : " LIMIT ?");
        try (var db = open(); var query = db.prepareStatement(sql)) {
            query.setString(1, local.toString());
            if (limit != null) query.setInt(2, limit);
            try (var result = query.executeQuery()) {
                var meta = result.getMetaData();
                List<String> columns = new ArrayList<>();
                List<List<Object>> rows = new ArrayList<>();
                for (int i = 1; i <= meta.getColumnCount(); ++i) columns.add(meta.getColumnLabel(i));
                while (result.next()) {
                    List<Object> row = new ArrayList<>(columns.size());
                    for (int i = 1; i <= columns.size(); ++i) {
                        Object value = result.getObject(i);
                        if (value != null) {
                            value = switch (meta.getColumnType(i)) {
                                case Types.DATE, Types.TIME -> value.toString();
                                case Types.TIMESTAMP -> result.getTimestamp(i).toLocalDateTime().toString();
                                case Types.FLOAT, Types.REAL, Types.DOUBLE ->
                                        Double.isFinite(result.getDouble(i)) ? value : null;
                                case Types.BOOLEAN, Types.TINYINT, Types.SMALLINT, Types.INTEGER,
                                        Types.BIGINT, Types.DECIMAL, Types.NUMERIC, Types.VARCHAR -> value;
                                default -> throw new IOException("unsupported Parquet column " + meta.getColumnTypeName(i));
                            };
                        }
                        row.add(value);
                    }
                    rows.add(row);
                }
                return new Table(columns, rows);
            }
        } catch (SQLException ex) {
            throw new IOException("Cannot read Parquet file: " + ex.getMessage(), ex);
        }
    }

    private static String type(List<? extends List<?>> rows, int index) {
        String type = null;
        for (var row : rows) {
            Object cell = row.get(index);
            if (cell == null) continue;
            String next = switch (cell) {
                case String text -> "VARCHAR";
                case Boolean flag -> "BOOLEAN";
                case Byte b -> "BIGINT";
                case Short s -> "BIGINT";
                case Integer i -> "BIGINT";
                case Long l -> "BIGINT";
                case Double d -> "DOUBLE";
                case Float f -> "DOUBLE";
                default -> throw new IllegalArgumentException("Parquet requires scalar cells");
            };
            if (type == null || type.equals(next)) type = next;
            else if (type.equals("BIGINT") && next.equals("DOUBLE")
                    || type.equals("DOUBLE") && next.equals("BIGINT")) type = "DOUBLE";
            else throw new IllegalArgumentException("incompatible Parquet cell types");
        }
        return type == null ? "VARCHAR" : type;
    }

    static byte[] serialize(List<String> columns, List<? extends List<?>> rows) {
        if (columns.isEmpty()) throw new IllegalArgumentException("Parquet requires columns");
        for (var row : rows)
            if (row.size() != columns.size()) throw new IllegalArgumentException("Parquet row width does not match columns");
        List<String> schema = new ArrayList<>();
        for (int i = 0; i < columns.size(); ++i) {
            String name = columns.get(i);
            if (name.isEmpty() || name.indexOf('\0') >= 0) throw new IllegalArgumentException("invalid Parquet column name");
            schema.add("\"" + name.replace("\"", "\"\"") + "\" " + type(rows, i));
        }
        try (var db = open(); var statement = db.createStatement()) {
            statement.execute("CREATE TABLE records (" + String.join(",", schema) + ")");
            var markers = String.join(",", Collections.nCopies(columns.size(), "?"));
            try (var insert = db.prepareStatement("INSERT INTO records VALUES (" + markers + ")")) {
                int pending = 0;
                for (var row : rows) {
                    for (int i = 0; i < row.size(); ++i) {
                        Object value = row.get(i);
                        if (value instanceof Double d && !Double.isFinite(d)
                                || value instanceof Float f && !Float.isFinite(f)) value = null;
                        insert.setObject(i + 1, value);
                    }
                    insert.addBatch();
                    if (++pending == 1000) {
                        insert.executeBatch();
                        pending = 0;
                    }
                }
                if (pending != 0) insert.executeBatch();
            }
            Path dir = Files.createTempDirectory("tradeswift-parquet-");
            Path file = dir.resolve("table.parquet");
            try (var copy = db.prepareStatement("COPY records TO ? (FORMAT PARQUET, COMPRESSION SNAPPY)")) {
                copy.setString(1, file.toString());
                copy.execute();
                return Files.readAllBytes(file);
            } finally {
                Files.deleteIfExists(file);
                Files.deleteIfExists(dir);
            }
        } catch (IOException | SQLException ex) {
            throw new IllegalStateException("Cannot serialize Parquet table", ex);
        }
    }
}
