#include "../cpp/fund_index_utils.hpp"

#include <cassert>
#include <cmath>
#include <iostream>

int main() {
  using tradeswift::funds::FundNavRow;
  const std::vector<FundNavRow> rows{
      {"master",10,std::nullopt,false,"2024-01-01",100.0,1000.0},
      {"master",10,std::nullopt,false,"2024-01-02",110.0,1100.0},
      {"feeder",11,10,true,"2024-01-01",1000.0,200.0},
      {"feeder",11,10,true,"2024-01-02",1050.0,300.0},
      {"solo",12,std::nullopt,true,"2024-01-01",10.0,100.0},
      {"solo",12,std::nullopt,true,"2024-01-02",11.0,100.0}};
  const auto adjusted=tradeswift::funds::master_adjusted_rows(rows);
  assert(adjusted.size()==4&&adjusted[1].aum==1100.0);
  const auto index=tradeswift::funds::quant_master_index(rows,"2023-12-31");
  assert(index.size()==2&&std::abs(index[0].percentage_change)<1e-12);
  assert(std::abs(index[1].percentage_change-.0541666666667)<1e-10);
  assert(std::abs(index[1].same_base_index-.0541666666667)<1e-10);
  const auto filtered=tradeswift::funds::generate_weighted_index({
      {"A","2024-01-01",2.0,10.0},{"B","2024-01-01",20.0,20.0}},"2023-12-31",{"A"});
  assert(filtered.size()==1&&std::abs(filtered[0].percentage_change)<1e-12);
  std::cout<<"Fund weighted index tests passed\n";
}
