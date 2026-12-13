#include "../cpp/cvm_open_funds_collector.hpp"

#include <cassert>
#include <iostream>

int main(){
  assert(!tradeswift::cvm::is_brazil_business_day("2024-01-01"));
  assert(!tradeswift::cvm::is_brazil_business_day("2024-03-29"));
  assert(!tradeswift::cvm::is_brazil_business_day("2024-11-20"));
  assert(tradeswift::cvm::is_brazil_business_day("2023-11-20"));
  assert(tradeswift::cvm::two_brazil_business_days_ago("2024-01-03")=="2023-12-29");
  const auto jobs=tradeswift::cvm::plan_open_fund_archives(2019,"2024-01-03");
  assert(jobs.size()==38&&jobs.front().filename=="inf_diario_fi_2019.zip");
  assert(jobs.back().filename=="inf_diario_fi_202312.zip"&&jobs.back().monthly);
  assert(jobs[1].url=="https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/HIST/inf_diario_fi_2020.zip");
  std::cout<<"CVM open-fund collector planning tests passed\n";
}
