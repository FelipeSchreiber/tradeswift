#include "parquet.hpp"

#include <cmath>
#include <cstdlib>
#include <duckdb.h>
#include <fstream>
#include <limits>
#include <set>
#include <stdexcept>

namespace tradeswift::ckan {
namespace {
namespace fs = std::filesystem;
struct Result {
  duckdb_result data{};
  ~Result() { duckdb_destroy_result(&data); }
  void check(duckdb_state status) {
    if (status == DuckDBError) {
      auto message = duckdb_result_error(&data);
      throw std::runtime_error(message ? message : "DuckDB query failed");
    }
  }
};
struct Statement {
  duckdb_prepared_statement handle = nullptr;
  ~Statement() {
    if (handle)
      duckdb_destroy_prepare(&handle);
  }
};
struct Appender {
  duckdb_appender handle = nullptr;
  ~Appender() {
    if (handle)
      duckdb_appender_destroy(&handle);
  }
  void check(duckdb_state status) {
    if (status == DuckDBError) {
      auto message = handle ? duckdb_appender_error(handle) : nullptr;
      throw std::runtime_error(message ? message : "DuckDB append failed");
    }
  }
};
struct Database {
  duckdb_database db = nullptr;
  duckdb_connection connection = nullptr;
  Database() {
    if (duckdb_open(nullptr, &db) == DuckDBError)
      throw std::runtime_error("DuckDB open failed");
    if (duckdb_connect(db, &connection) == DuckDBError) {
      duckdb_close(&db);
      throw std::runtime_error("DuckDB connect failed");
    }
  }
  Database(const Database &) = delete;
  ~Database() {
    duckdb_disconnect(&connection);
    duckdb_close(&db);
  }
  void execute(const std::string &sql) {
    Result result;
    result.check(duckdb_query(connection, sql.c_str(), &result.data));
  }
  void file_query(const std::string &sql, const fs::path &file,
                  Result &result) {
    Statement stmt;
    if (duckdb_prepare(connection, sql.c_str(), &stmt.handle) == DuckDBError) {
      auto message = stmt.handle ? duckdb_prepare_error(stmt.handle) : nullptr;
      throw std::runtime_error(message ? message : "DuckDB prepare failed");
    }
    if (duckdb_bind_varchar(stmt.handle, 1, file.c_str()) == DuckDBError)
      throw std::runtime_error("DuckDB path binding failed");
    result.check(duckdb_execute_prepared(stmt.handle, &result.data));
  }
};
struct Scratch {
  fs::path dir;
  Scratch() {
    auto pattern =
        (fs::temp_directory_path() / "tradeswift-parquet-XXXXXX").string();
    if (!mkdtemp(pattern.data()))
      throw std::runtime_error("failed to create Parquet temporary directory");
    dir = pattern;
  }
  ~Scratch() {
    std::error_code ec;
    fs::remove(dir / "table.parquet", ec);
    fs::remove(dir, ec);
  }
};

Json cell(duckdb_result &data, idx_t c, idx_t r) {
  if (duckdb_value_is_null(&data, c, r))
    return nullptr;
  auto type = duckdb_column_type(&data, c);
  switch (type) {
  case DUCKDB_TYPE_BOOLEAN:
    return duckdb_value_boolean(&data, c, r);
  case DUCKDB_TYPE_TINYINT:
  case DUCKDB_TYPE_SMALLINT:
  case DUCKDB_TYPE_INTEGER:
  case DUCKDB_TYPE_BIGINT:
    return duckdb_value_int64(&data, c, r);
  case DUCKDB_TYPE_UTINYINT:
  case DUCKDB_TYPE_USMALLINT:
  case DUCKDB_TYPE_UINTEGER:
  case DUCKDB_TYPE_UBIGINT:
    return duckdb_value_uint64(&data, c, r);
  case DUCKDB_TYPE_FLOAT:
  case DUCKDB_TYPE_DOUBLE:
  case DUCKDB_TYPE_DECIMAL: {
    const double value = duckdb_value_double(&data, c, r);
    return std::isfinite(value) ? Json(value) : Json(nullptr);
  }
  case DUCKDB_TYPE_VARCHAR:
  case DUCKDB_TYPE_DATE:
  case DUCKDB_TYPE_TIME:
  case DUCKDB_TYPE_TIMESTAMP:
  case DUCKDB_TYPE_TIMESTAMP_S:
  case DUCKDB_TYPE_TIMESTAMP_MS:
  case DUCKDB_TYPE_TIMESTAMP_NS: {
    auto value = duckdb_value_string(&data, c, r);
    if (!value.data)
      throw std::runtime_error("invalid Parquet string");
    std::string text(value.data, value.size);
    duckdb_free(value.data);
    if (type != DUCKDB_TYPE_VARCHAR && text.size() > 10 && text[10] == ' ')
      text[10] = 'T';
    return text;
  }
  default:
    throw std::runtime_error("unsupported Parquet column type");
  }
}

std::string identifier(const std::string &name) {
  if (name.empty() || name.find('\0') != name.npos)
    throw std::invalid_argument("invalid Parquet column name");
  std::string result = "\"";
  for (char ch : name) {
    if (ch == '"')
      result += '"';
    result += ch;
  }
  return result + '"';
}

std::string column_type(const std::vector<std::vector<Json>> &rows,
                        size_t index) {
  std::string type;
  for (const auto &row : rows) {
    const auto &v = row[index];
    if (v.is_null())
      continue;
    std::string current;
    if (v.is_boolean())
      current = "BOOLEAN";
    else if (v.is_number_integer())
      current = "BIGINT";
    else if (v.is_number_float())
      current = "DOUBLE";
    else if (v.is_string())
      current = "VARCHAR";
    else
      throw std::invalid_argument("Parquet requires scalar cells");
    if (type.empty() || type == current)
      type = current;
    else if ((type == "BIGINT" && current == "DOUBLE") ||
             (type == "DOUBLE" && current == "BIGINT"))
      type = "DOUBLE";
    else
      throw std::invalid_argument("incompatible Parquet cell types");
  }
  return type.empty() ? "VARCHAR" : type;
}
} // namespace

Json parquet_table(const fs::path &file, std::optional<std::size_t> limit) {
  auto local = fs::canonical(file);
  if (!fs::is_regular_file(local) ||
      local.string().find_first_of("*?[]") != std::string::npos)
    throw std::runtime_error("expected one local Parquet file");
  Database db;
  db.execute("SET threads=2");
  Result result;
  std::string sql = "SELECT * FROM read_parquet(?, hive_partitioning=false)";
  if (limit)
    sql += " LIMIT " + std::to_string(*limit);
  db.file_query(sql, local, result);
  auto &data = result.data;
  Json columns = Json::array(), rows = Json::array();
  const auto width = duckdb_column_count(&data);
  for (idx_t c = 0; c < width; ++c)
    columns.push_back(duckdb_column_name(&data, c));
  for (idx_t r = 0; r < duckdb_row_count(&data); ++r) {
    Json row = Json::array();
    for (idx_t c = 0; c < width; ++c)
      row.push_back(cell(data, c, r));
    rows.push_back(std::move(row));
  }
  return {{"columns", std::move(columns)}, {"rows", std::move(rows)}};
}

std::string parquet_bytes(const std::vector<std::string> &columns,
                          const std::vector<std::vector<Json>> &rows) {
  if (columns.empty())
    throw std::invalid_argument("Parquet requires columns");
  for (const auto &row : rows)
    if (row.size() != columns.size())
      throw std::invalid_argument("Parquet row width does not match columns");
  Database db;
  db.execute("SET threads=2");
  std::string definition = "CREATE TABLE records (";
  for (size_t i = 0; i < columns.size(); ++i) {
    if (i)
      definition += ",";
    definition += identifier(columns[i]) + " " + column_type(rows, i);
  }
  db.execute(definition + ")");
  Appender app;
  app.check(
      duckdb_appender_create(db.connection, nullptr, "records", &app.handle));
  for (const auto &row : rows) {
    for (const auto &cell : row) {
      if (cell.is_null())
        app.check(duckdb_append_null(app.handle));
      else if (cell.is_boolean())
        app.check(duckdb_append_bool(app.handle, cell.get<bool>()));
      else if (cell.is_number_integer()) {
        if (cell.is_number_unsigned() &&
            cell.get<uint64_t>() >
                uint64_t(std::numeric_limits<int64_t>::max()))
          throw std::invalid_argument("Parquet integer outside int64 range");
        app.check(duckdb_append_int64(app.handle, cell.get<int64_t>()));
      } else if (cell.is_number_float()) {
        const double value = cell.get<double>();
        app.check(std::isfinite(value) ? duckdb_append_double(app.handle, value)
                                       : duckdb_append_null(app.handle));
      } else {
        const auto &value = cell.get_ref<const std::string &>();
        app.check(duckdb_append_varchar_length(app.handle, value.data(),
                                               value.size()));
      }
    }
    app.check(duckdb_appender_end_row(app.handle));
  }
  app.check(duckdb_appender_close(app.handle));
  Scratch tmp;
  const auto file = tmp.dir / "table.parquet";
  Result result;
  db.file_query("COPY records TO ? (FORMAT PARQUET, COMPRESSION SNAPPY)", file,
                result);
  std::ifstream in(file, std::ios::binary);
  if (!in)
    throw std::runtime_error("failed to open generated Parquet file");
  return std::string(std::istreambuf_iterator<char>(in), {});
}
} // namespace tradeswift::ckan
