#include "../cpp/fund_benchmark_utils.hpp"

#include <cassert>
#include <cmath>
#include <iostream>

int main() {
  const auto treated=tradeswift::funds::treat_index({
      {"2024-01-01",100.0},{"2024-01-02",101.0},{"2024-01-03",100.5}},"2024-01-02","2024-01-03");
  assert(treated.size()==2&&std::abs(*treated[0].same_base_value)<1e-12);
  assert(std::abs(*treated[1].same_base_value-(100.5/101.0-1.0))<1e-12);
  const auto excess=tradeswift::funds::calculate_excess_return({{"2024-01-03",-.004}},{{"2024-01-03",.002}});
  assert(std::abs(*excess[0].value+.006)<1e-12);
  bool missing_failed=false;
  try{(void)tradeswift::funds::calculate_excess_return({{"2024-01-03",0.0}},{});}catch(const std::invalid_argument&){missing_failed=true;}
  assert(missing_failed);

  std::vector<tradeswift::funds::NavValue> nav;
  for(int i=0;i<64;++i)nav.push_back({"A","2024-01-01",static_cast<double>(i)});
  const auto variations=tradeswift::funds::calculate_three_month_variation(nav);
  assert(*variations[62].three_month_variation==62.0&&*variations[63].three_month_variation==62.0);
  std::cout<<"Fund benchmark utility tests passed\n";
}
