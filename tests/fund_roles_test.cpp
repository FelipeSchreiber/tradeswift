#include "../cpp/fund_roles.hpp"

#include <cassert>
#include <iostream>

int main() {
  const auto rows = tradeswift::funds::build_role_table({"F","E","D","C","B","A"}, {
      {"A", {{"B",90.0},{"X",10.0}}},
      {"B", {{"C",95.0},{"X",5.0}}},
      {"D", {{"X",60.0},{"Y",40.0}}},
      {"E", {{"X",-1.0}}}});
  assert(rows.size() == 6);
  assert(rows[0].cnpj == "A" && rows[0].label == "Feeder" && rows[0].top_percentage == 90.0);
  assert(rows[1].cnpj == "B" && rows[1].label == "Feeder+Master");
  assert(rows[2].cnpj == "C" && rows[2].label == "Master");
  assert(rows[3].cnpj == "D" && rows[3].label == "Principal (diversificado)");
  assert(rows[4].cnpj == "E" && !rows[4].has_cda_position && rows[4].label == "Principal (sem posicao em cotas)");
  assert(rows[5].cnpj == "F" && !rows[5].has_cda_position && rows[5].label == "Principal (sem posicao em cotas)");
  std::cout << "Fund structural role tests passed\n";
}
