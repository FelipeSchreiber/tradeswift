#include "../cpp/fund_date_utils.hpp"

#include <cassert>
#include <iostream>

int main() {
  using tradeswift::funds::FundNavRow;
  const std::vector<FundNavRow> rows{
      {"A",1,std::nullopt,false,"2024-01-30",1.0,1.0},
      {"A",1,std::nullopt,false,"2024-01-31",1.0,1.0},
      {"A",1,std::nullopt,false,"2024-02-01",1.0,1.0},
      {"A",1,std::nullopt,false,"2024-02-29",1.0,1.0},
      {"A",1,std::nullopt,false,"2024-03-01",1.0,1.0}};
  const auto january=tradeswift::funds::filter_current_month(rows,"2024-01-31");
  assert(january.size()==2&&january.back().date=="2024-02-01");
  assert(tradeswift::funds::filter_from_date(rows,"2024-02-29").size()==2);
  assert(tradeswift::funds::add_asq({"a"})==std::vector<std::string>({"a",tradeswift::funds::kAsqCnpj}));
  assert(tradeswift::funds::add_asq({tradeswift::funds::kAsqCnpj}).size()==1);
  assert(tradeswift::funds::find_predecessor_date({"2024-01-02","2024-01-01"},"2024-02-01")=="2024-01-01");
  assert(!tradeswift::funds::find_predecessor_date({},"2024-02-01"));
  std::cout<<"Fund date utility tests passed\n";
}
