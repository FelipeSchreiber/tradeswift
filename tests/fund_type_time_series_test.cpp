#include "../cpp/fund_type_time_series.hpp"

#include <cassert>
#include <iostream>

int main() {
  const auto months = tradeswift::funds::collapse_to_fund_months({
      {"A","2024-01-02","FIF","original"}, {"A","2024-01-31","CLASSES - FIF","preenchido_proximo"},
      {"B","2024-01-10","DESCONHECIDO","desconhecido"}, {"A","2024-02-29","CLASSE FIF/FAPI","original"}});
  assert(months.size() == 3 && months[0].cnpj == "B");
  assert(months[1].category == "CLASSES - FIF" && months[1].inferred);
  const auto resolved = tradeswift::funds::resolve_fund_categories(months, {
      {"A","Multimercado","2024-01-01","2024-01-31"},
      {"A","Renda Fixa","2024-02-01",""}});
  assert(resolved[1].category == "RCVM175: Multimercado");
  assert(resolved[2].category == "RCVM175: Renda Fixa");
  const auto series = tradeswift::funds::build_fund_type_series(resolved);
  assert(series.unknown_percentage.size() == 2);
  assert(series.unknown_percentage[0].unknown_count == 1 && series.unknown_percentage[0].total_count == 2);
  assert(series.unknown_percentage[0].percentage == 50.0);
  std::cout << "Fund type time-series tests passed\n";
}
