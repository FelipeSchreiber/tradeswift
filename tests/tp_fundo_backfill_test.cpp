#include "../cpp/tp_fundo_backfill.hpp"

#include <cassert>
#include <iostream>

int main() {
  using tradeswift::funds::FundObservation;
  const auto rows = tradeswift::funds::backfill_fund_types({
      {"2", "2020-01-01", "FIP"}, {"2", "2020-02-15", std::nullopt}, {"2", "2020-04-01", "FII"},
      {"1", "2000-01-01", std::nullopt}, {"1", "2020-01-01", "FIF"}}, 90);
  assert(rows.size() == 5 && rows[0].cnpj == "1");
  assert(rows[0].corrected_type == "DESCONHECIDO");
  assert(rows[3].corrected_type == "FIP" && rows[3].source == "preenchido_proximo");

  const auto tie = tradeswift::funds::backfill_fund_types({
      {"123", "2020-01-01", "FIP"}, {"123", "2020-01-11", std::nullopt}, {"123", "2020-01-21", "FII"},
      {"45", "2020-01-01", std::nullopt}, {"46", "2020-01-01", std::nullopt}}, 10);
  assert(tie[1].corrected_type == "FIP");
  const auto resolved = tradeswift::funds::apply_structural_register(tie, {
      {"00000000000045", "FIDC"}, {"00000000000046", "FI"}});
  assert(resolved[3].corrected_type == "FIDC" && resolved[3].source == "cadastro_estrutural");
  assert(resolved[4].corrected_type == "DESCONHECIDO");
  assert(tradeswift::funds::normalize_cnpj("12.3") == "00000000000123");
  std::cout << "Fund type backfill tests passed\n";
}
