#include "../cpp/fund_series_performance.hpp"

#include <cassert>
#include <cmath>
#include <iostream>

int main() {
  const std::vector<tradeswift::funds::FundObservation> rows{
      {"A","2024-01-02","Alpha",10.0},{"A","2024-01-01","Alpha",8.0},
      {"A","2024-01-03","Alpha",11.0},{"B","2024-01-01","Beta",5.0}};
  const auto indexed=tradeswift::funds::make_same_base_index(
      {rows[0],rows[1],rows[2]},std::string("2024-01-01"),true,false);
  assert(indexed.size()==3&&std::abs(*indexed[1].same_base_quota-.25)<1e-12);
  const auto compared=tradeswift::funds::return_funds_compared(rows,{"A"});
  assert(compared.size()==3&&!compared[0].percentage_change);
  assert(std::abs(*compared[1].percentage_change-.25)<1e-12);
  assert(std::abs(*compared[2].percentage_change-.1)<1e-12);
  assert(std::abs(*compared[2].same_base_quota-.375)<1e-12);
  std::cout<<"Fund series performance tests passed\n";
}
