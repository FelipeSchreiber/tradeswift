#include "../cpp/ckan_pipe.hpp"
#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main() {
  using namespace tradeswift::ckan;
  const auto root = std::filesystem::temp_directory_path() / "tradeswift-ckan-pipe-test";
  std::filesystem::remove_all(root);
  Pipe pipe(root);
  Dataset dataset("Prices", "Prices", "Acme");
  Resource resource; resource.name = "bars"; resource.path = "bars.csv";
  const std::string csv = "a,b\n1,2\n";
  const auto descriptor = pipe.ingest(csv, 1, dataset, resource);
  assert(descriptor == root / "acme/prices/datapackage.json");
  assert(pipe.read_resource("acme", "prices", "bars") == csv);
  const Json package = pipe.load_datapackage("acme", "prices");
  assert(package["resources"][0]["bytes"] == 8);
  assert(package["resources"][0]["hash"] == "sha256:492d5ea496056f1a6a6592241032fab764c321596317930b4fa0e1e8bc3b7470");
  assert(package["resources"][0]["rowcount"] == 1);
  pipe.ingest(csv, 1, dataset, resource);
  assert(pipe.load_datapackage("acme", "prices")["resources"].size() == 1);
  assert(pipe.load_catalog()["datasets"].size() == 1);

  Dataset typed_dataset("Typed Prices", "Typed Prices", "Acme");
  Resource typed_resource; typed_resource.name = "typed-bars"; typed_resource.path = "typed-bars.csv";
  const std::vector<std::string> columns = {"name", "value", "flag", "missing"};
  const std::vector<std::vector<Json>> rows = {
      {"alpha", 1.0, true, nullptr}, {"item,2", 1.25, false, nullptr}, {"say \"hi\"", 2.0, true, nullptr}};
  pipe.ingest_csv(columns, rows, typed_dataset, typed_resource);
  std::ifstream fixture("tests/fixtures/ckan-csv/reference.csv", std::ios::binary);
  const std::string expected((std::istreambuf_iterator<char>(fixture)), {});
  assert(pipe.read_resource("acme", "typed-prices", "typed-bars") == expected);
  assert(pipe.load_datapackage("acme", "typed-prices")["resources"][0]["rowcount"] == 3);
  const Json csv_records = pipe.read_resource_records("acme", "typed-prices", "typed-bars");
  assert(csv_records.size() == 3 && csv_records[0]["name"] == "alpha");
  assert(csv_records[0]["value"].is_number_float() && csv_records[0]["value"] == 1.0);
  assert(csv_records[0]["flag"].is_boolean() && csv_records[0]["flag"] == true);
  assert(csv_records[0]["missing"].is_null());
  std::ifstream json_fixture("tests/fixtures/ckan-csv/reference.json", std::ios::binary);
  const std::string expected_json((std::istreambuf_iterator<char>(json_fixture)), {});
  Resource json_resource; json_resource.name = "typed-json"; json_resource.path = "typed.json"; json_resource.format = "json";
  pipe.ingest_records(columns, rows, typed_dataset, json_resource);
  assert(pipe.read_resource("acme", "typed-prices", "typed-json") == expected_json);
  assert(pipe.read_resource_records("acme", "typed-prices", "typed-json")[0]["value"] == 1.0);
  Resource ndjson_resource; ndjson_resource.name = "typed-ndjson"; ndjson_resource.path = "typed.ndjson"; ndjson_resource.format = "ndjson";
  pipe.ingest_records(columns, rows, typed_dataset, ndjson_resource);
  assert(pipe.read_resource("acme", "typed-prices", "typed-ndjson") == expected_json);
  Resource latin1_resource; latin1_resource.name = "latin1"; latin1_resource.path = "latin1.csv"; latin1_resource.encoding = "ISO-8859-1";
  pipe.ingest_csv({"name", "value"}, {{"ação", 1}, {"São Paulo", 2}}, typed_dataset, latin1_resource);
  std::ifstream latin1_fixture("tests/fixtures/ckan-csv/latin1-reference.csv", std::ios::binary);
  const std::string expected_latin1((std::istreambuf_iterator<char>(latin1_fixture)), {});
  assert(pipe.read_resource("acme", "typed-prices", "latin1") == expected_latin1);
  const auto decoded = pipe.read_resource_records("acme", "typed-prices", "latin1");
  assert(decoded[0]["name"] == "ação" && decoded[1]["name"] == "São Paulo");
  Resource unicode_json; unicode_json.name = "unicode-json"; unicode_json.path = "unicode.json"; unicode_json.format = "json";
  pipe.ingest_records({"name", "value"}, {{"ação", 1.0}, {"São Paulo", 2.0}, {"🌊", 3.0}}, typed_dataset, unicode_json);
  std::ifstream unicode_fixture("tests/fixtures/ckan-csv/unicode-reference.json", std::ios::binary);
  const std::string expected_unicode((std::istreambuf_iterator<char>(unicode_fixture)), {});
  assert(pipe.read_resource("acme", "typed-prices", "unicode-json") == expected_unicode);
  Resource precision_json; precision_json.name = "precision-json"; precision_json.path = "precision.json"; precision_json.format = "json";
  pipe.ingest_records({"value"}, {{1.123456789012}, {1.23456789125}, {1.2345e-11}}, typed_dataset, precision_json);
  std::ifstream precision_fixture("tests/fixtures/ckan-csv/precision-reference.json", std::ios::binary);
  const std::string expected_precision((std::istreambuf_iterator<char>(precision_fixture)), {});
  assert(pipe.read_resource("acme", "typed-prices", "precision-json") == expected_precision);
  Resource parquet;
  parquet.name = "columnar";
  parquet.path = "bars.parquet";
  parquet.format = "parquet";
  pipe.ingest_records(columns, rows, typed_dataset, parquet);
  const auto bytes = pipe.read_resource("acme", "typed-prices", "columnar");
  assert(bytes.substr(0,4) == "PAR1" && bytes.substr(bytes.size()-4) == "PAR1");
  assert(parquet.bytes == bytes.size() && parquet.rowcount == 3);
  assert(parquet.hash == "sha256:" + tradeswift::sha256_hex(bytes));
  assert(pipe.read_resource_records("acme", "typed-prices", "columnar") == csv_records);
  const auto imported = parquet_table("tests/stack/ckan/bars.parquet", 2);
  assert(imported["columns"] == Json::array({"fund","number","value","active","missing"}));
  assert(imported["rows"] == Json::array({Json::array({"São Paulo",7,.375,true,nullptr}),
                                          Json::array({"🌊",8,nullptr,false,nullptr})}));
  pipe.ingest_records({"quote\"name", "number"}, {{"a'b", 7}, {"🌊", 1.25}}, typed_dataset, parquet);
  const auto mixed = pipe.read_resource_records("acme", "typed-prices", "columnar");
  assert(mixed[0]["quote\"name"] == "a'b" && mixed[1]["number"] == 1.25);
  pipe.ingest_records(columns, {}, typed_dataset, parquet);
  assert(pipe.read_resource_records("acme", "typed-prices", "columnar").empty());
  std::filesystem::remove_all(root);
  std::cout << "CKAN pipe persistence and upsert tests passed\n";
}
