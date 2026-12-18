#include "../cpp/income_statement_processor.hpp"

#include <cassert>
#include <cmath>
#include <iostream>

int main(){
  using tradeswift::cvm::IncomeInput;
  auto row=[](std::string statement,std::string code,std::string description,std::string value,
      std::string start,std::string end,std::string refer,std::string version,std::string order,std::string scope){
    return IncomeInput{"12.345.678/0001-00",refer,version,"Acme","123","UNIDADE",order,start,end,
        code,description,value,statement,scope};
  };
  const auto built=tradeswift::cvm::build_income_statement({
      row("DRE","3.01","Receita de venda","100","2023-01-01","2023-12-31","2024-03-01","1","ÚLTIMO","con"),
      row("DRE","3.01","Receita de venda","110","2023-01-01","2023-12-31","2024-04-01","2","ÚLTIMO","con"),
      row("DRE","3.01","Receita acumulada parcial","999","2023-10-01","2023-12-31","2024-04-01","2","ÚLTIMO","con"),
      row("DRE","3.01","Receita de venda","25","2023-01-01","2023-03-31","2023-05-01","1","ÚLTIMO","con"),
      row("DRE","3.01","Receita de venda","40","2024-01-01","2024-03-31","2024-05-01","1","ÚLTIMO","con"),
      row("DVA","7.04.01","Depreciação, amortização e exaustão","-2","2024-01-01","2024-03-31","2024-05-01","1","ÚLTIMO","con"),
      row("DRE","3.01","Comparativo","500","2024-01-01","2024-03-31","2024-05-01","1","PENÚLTIMO","con"),
      row("DRE","3.01","Lucro do período","0","2024-01-01","2024-03-31","2024-05-01","1","ÚLTIMO","ind")});
  assert(built.size()==4);
  bool fy=false,qtr=false,da=false;
  for(const auto& r:built){
    if(r.item=="receita"&&r.end_date=="2023-12-31"){fy=true;assert(r.ytd==110&&r.has_ltm&&r.ltm==110);}
    if(r.item=="receita"&&r.end_date=="2024-03-31"){qtr=true;assert(r.has_ltm&&r.ltm==125&&r.quarter=="2024T1");}
    if(r.item=="da"){da=true;assert(r.ytd==2&&!r.has_ltm);}
  }
  assert(fy&&qtr&&da);
  std::cout<<"CVM income-statement processor tests passed\n";
}
