#include "../cpp/signal_data_gatherer.hpp"

#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main() {
  const auto root = std::filesystem::temp_directory_path() / "tradeswift-signal-data-gatherer-test";
  const auto input = root / "input", output = root / "output" / "di_x_data.csv";
  std::filesystem::remove_all(root);
  std::filesystem::create_directories(input);
  { std::ofstream f(input / "x_di_alpha.csv"); f << "date,alpha_signal\n2025-01-01T14:00:00,1\n2025-01-02,0\n"; }
  { std::ofstream f(input / "x_di_beta.csv"); f << "date,beta_signal\n2025-01-02,-1\n2025-01-03,1\n"; }
  { std::ofstream f(input / "ignored.csv"); f << "date,other\n2025-01-01,9\n"; }
  const auto rows = tradeswift::etl::gather_signal_data(input, "_signal", {{"di", output}}, {"di"}, {"generic"});
  assert(rows.size() == 1 && rows[0].dates == 3 && rows[0].columns == 2);
  std::ifstream in(output);
  const std::string text(std::istreambuf_iterator<char>(in), {});
  assert(text == "date,x_di_alpha,x_di_beta\n2025-01-01,1,\n2025-01-02,0,-1\n2025-01-03,,1\n");
  std::filesystem::remove_all(root);
  std::cout << "Signal data gatherer tests passed\n";
}
