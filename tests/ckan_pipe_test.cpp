#include "../cpp/ckan_pipe.hpp"
#include <cassert>
#include <filesystem>
#include <iostream>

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
  std::filesystem::remove_all(root);
  std::cout << "CKAN pipe persistence and upsert tests passed\n";
}
