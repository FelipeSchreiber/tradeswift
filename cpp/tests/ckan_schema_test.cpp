#include "../cpp/ckan_schema.hpp"
#include <cassert>
#include <fstream>
#include <iostream>
#include <regex>

int main() {
  using namespace tradeswift::ckan;
  Resource resource;
  resource.name = "prices"; resource.path = "prices.csv"; resource.created = "2024-01-01T00:00:00+00:00";
  resource.last_modified = "2024-01-02T00:00:00+00:00"; resource.fields = {{"date", "datetime", "UTC session date", ""}, {"close", "number", "", ""}};
  resource.primary_key = {"date"}; resource.bytes = 19; resource.has_bytes = true; resource.hash = "sha256:abc";
  resource.rowcount = 2; resource.has_rowcount = true;
  Dataset dataset("ACME Prices", "Daily prices", "ACME Markets");
  dataset.description = "Fixture"; dataset.keywords = {"prices", "daily"};
  dataset.created = resource.created; dataset.last_modified = resource.last_modified; dataset.resources.push_back(resource);
  std::ifstream input("tests/fixtures/ckan-schema-reference.json");
  Json expected; input >> expected;
  assert(dataset.to_datapackage() == expected);
  assert(slugify(" !!! ") == "dataset");
  assert(frictionless_type("datetime64[ns, UTC]") == "datetime");
  assert(frictionless_type("timedelta64[ns]") == "duration");
  assert(frictionless_type("Int64") == "integer");
  assert(frictionless_type("bool") == "boolean");
  assert(frictionless_type("float64") == "number");
  assert(fields_from_dtypes({{"x", "int64"}}).front().type == "integer");
  assert(std::regex_match(utcnow_iso(), std::regex("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\\+00:00")));
  std::cout << "CKAN schema Python fixture parity passed\n";
}
