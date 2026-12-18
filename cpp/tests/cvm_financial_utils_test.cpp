#include "../cpp/cvm_financial_utils.hpp"

#include <cassert>
#include <cmath>
#include <iostream>

using tradeswift::cvm::Row;

int main() {
  assert(tradeswift::cvm::norm_description(" Patrimônio Líquido ") == "patrimonio liquido");
  assert(tradeswift::cvm::is_equity_description("Patrimônio Líquido Consolidado"));
  assert(tradeswift::cvm::income_statement_item("3.01", "anything") == "receita");
  assert(tradeswift::cvm::income_statement_item("3.99", "Resultado antes do resultado financeiro e tributos") == "ebit");
  assert(tradeswift::cvm::income_statement_item("3.99", "Lucro líquido do período") == "lucro_liquido");
  assert(!tradeswift::cvm::income_statement_item("3.99", "Lucro antes do período"));
  assert(tradeswift::cvm::quarter_label(2024, 3) == "2024T1");
  assert(tradeswift::cvm::quarter_label(2024, 4) == "2024T2");
  assert(tradeswift::cvm::quarter_label(2024, 12) == "2024T4");
  Row current{{"ORDEM_EXERC", "ÚLTIMO"}}, prior{{"ORDEM_EXERC", "Penúltimo"}};
  const auto filtered = tradeswift::cvm::current_only({current, prior, {}});
  assert(filtered.size() == 2 && filtered.front() == current);
  assert(tradeswift::cvm::to_reais("1.25", "MILHAO") == 1250000.0);
  assert(tradeswift::cvm::to_reais("2", "MIL") == 2000.0);
  assert(tradeswift::cvm::to_reais("3", "unexpected") == 3.0);
  assert(!tradeswift::cvm::to_reais("bad", "MIL"));

  std::vector<Row> filings{
      {{"DT_REFER", "2024-03-01"}, {"VERSAO", "2"}, {"CD_CVM", "123"}, {"CD_CONTA", "1.01"}, {"label", "old"}},
      {{"DT_REFER", "2024-04-01"}, {"VERSAO", "1"}, {"CD_CVM", "123"}, {"CD_CONTA", "1.01"}, {"label", "new-date"}},
      {{"DT_REFER", "2024-04-01"}, {"VERSAO", "3"}, {"CD_CVM", "123"}, {"CD_CONTA", "1.01"}, {"label", "new-version"}},
      {{"DT_REFER", "2024-04-01"}, {"VERSAO", "bad"}, {"CD_CVM", "123"}, {"CD_CONTA", "1.01"}, {"label", "bad-version"}}};
  const auto latest = tradeswift::cvm::keep_latest_filing(filings, {"CD_CVM", "CD_CONTA"});
  assert(latest.size() == 1 && latest[0].at("label") == "new-version");
  std::cout << "CVM financial utility tests passed\n";
}
