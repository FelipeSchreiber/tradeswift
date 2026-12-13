#include "../cpp/balance_sheet_processor.hpp"

#include <cassert>
#include <iostream>

int main() {
  using tradeswift::cvm::BalanceInput;
  auto row=[](std::string refer,std::string version,std::string account,std::string description,
              std::string value,std::string order,std::string scope){
    return BalanceInput{"12.345.678/0001-00",refer,version,"Acme","123","MIL",order,
        "2024-03-31",account,description,value,"S","passivo",scope};
  };
  const auto built=tradeswift::cvm::build_balance_sheet({
      row("2024-04-01","2","1.01","Current assets","1.5","ÚLTIMO","con"),
      row("2024-05-01","1","1.01","Current assets","2","ÚLTIMO","con"),
      row("2024-04-01","1","1.01.01","Caixa","3","ÚLTIMO","con"),
      row("2024-04-01","1","1.01.03","Other cash","4","ÚLTIMO","con"),
      row("2024-04-01","1","2.07","Patrimônio Líquido","5","ÚLTIMO","ind"),
      row("2024-04-01","3","1.01","Comparative","100","PENÚLTIMO","con")});
  assert(built.size()==3&&built[0].value==2000.0&&built[0].quarter=="2024T1");
  assert(built[1].account_description=="Caixa"&&built[2].equity);
  const auto companies=tradeswift::cvm::balance_sheet_companies_index(built);
  assert(companies.size()==1&&companies[0].period_count==1&&companies[0].scopes=="con,ind");
  std::cout<<"CVM balance-sheet processor tests passed\n";
}
