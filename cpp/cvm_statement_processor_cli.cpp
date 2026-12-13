#include "cvm_statement_files.hpp"

#include <cstdlib>
#include <iostream>
#include <map>
#include <set>
#include <stdexcept>

namespace {
std::filesystem::path default_raw(){const char* lake=std::getenv("TRADESWIFT_DATA_LAKE");return std::filesystem::path(lake&&*lake?lake:"data_lake")/"cvm/balancos_cia_aberta";}
[[noreturn]] void usage(){throw std::invalid_argument("Usage: cvm-statement-processor <balance|income> [raw-dir] [output-dir]");}
}
int main(int argc,char** argv){
  try {
    if(argc<2||argc>4)usage();
    const std::string mode=argv[1];const auto raw=argc>2?std::filesystem::path(argv[2]):default_raw();const auto output=argc>3?std::filesystem::path(argv[3]):raw/"processed";
    if(mode=="balance"){
      const auto rows=tradeswift::cvm::load_balance_sheets(raw);tradeswift::cvm::write_balance_sheets(output,rows);
      std::set<std::string> companies,periods;for(const auto& row:rows){companies.insert(row.cvm_code);periods.insert(row.end_date);}
      const auto index=tradeswift::cvm::balance_sheet_companies_index(rows);
      std::cout<<"bp_timeseries: "<<rows.size()<<" linhas, "<<companies.size()<<" empresas -> "<<(output/"bp_timeseries.csv").string()<<'\n';
      std::cout<<"bp_companies:  "<<index.size()<<" empresas -> "<<(output/"bp_companies.csv").string()<<'\n';
      std::cout<<"períodos: "<<(periods.empty()?"NaT":*periods.begin())<<" … "<<(periods.empty()?"NaT":*periods.rbegin())<<'\n';
    }else if(mode=="income"){
      const auto rows=tradeswift::cvm::load_income_statements(raw);tradeswift::cvm::write_income_statements(output,rows);
      std::set<std::string> companies,periods;std::map<std::string,std::pair<std::size_t,std::size_t>> coverage;
      for(const auto& row:rows){companies.insert(row.cvm_code);periods.insert(row.end_date);auto& count=coverage[row.item];++count.second;if(row.has_ltm)++count.first;}
      std::cout<<"dre_timeseries: "<<rows.size()<<" linhas, "<<companies.size()<<" empresas -> "<<(output/"dre_timeseries.csv").string()<<'\n';
      std::cout<<"períodos: "<<(periods.empty()?"NaT":*periods.begin())<<" … "<<(periods.empty()?"NaT":*periods.rbegin())<<'\n';
      for(const auto& item:coverage)std::cout<<item.first<<": "<<(100.0*item.second.first/item.second.second)<<"% com LTM\n";
    }else usage();
    return 0;
  }catch(const std::exception& error){std::cerr<<"CVM statement processor: "<<error.what()<<'\n';return 2;}
}
