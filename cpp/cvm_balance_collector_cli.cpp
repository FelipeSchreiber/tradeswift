#include "cvm_balance_collector.hpp"

#include <algorithm>
#include <cctype>
#include <cstdlib>
#include <ctime>
#include <iomanip>
#include <iostream>
#include <stdexcept>
#include <vector>

namespace {
std::string value(int& index,int argc,char** argv,const std::string& option){if(index+1>=argc)throw std::invalid_argument("Missing value for "+option);return argv[++index];}
int year_value(int& index,int argc,char** argv,const std::string& option){return std::stoi(value(index,argc,argv,option));}
}

int main(int argc,char** argv){
  try {
    tradeswift::cvm::BalanceCollectorOptions options;std::string doc="dfp",scope="both",mode="smart",statements="BPA,BPP,DRE,DVA";bool all=false,force=false;
    for(int i=1;i<argc;++i){const std::string arg=argv[i];
      if(arg=="--doc")doc=value(i,argc,argv,arg);
      else if(arg=="--start-year")options.start_year=year_value(i,argc,argv,arg);
      else if(arg=="--end-year")options.end_year=year_value(i,argc,argv,arg);
      else if(arg=="--statements")statements=value(i,argc,argv,arg);
      else if(arg=="--all-statements")all=true;
      else if(arg=="--scope")scope=value(i,argc,argv,arg);
      else if(arg=="--mode")mode=value(i,argc,argv,arg);
      else if(arg=="--force")force=true;
      else if(arg=="--refresh-years")options.refresh_years=year_value(i,argc,argv,arg);
      else if(arg=="--plan")options.dry_run=true;
      else throw std::invalid_argument("Unknown argument: "+arg);
    }
    std::transform(doc.begin(),doc.end(),doc.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));});
    if(doc=="both")options.docs={"DFP","ITR"};else if(doc=="dfp"||doc=="itr")options.docs={doc};else throw std::invalid_argument("--doc must be dfp, itr, or both");
    if(scope=="both")options.scopes={"con","ind"};else if(scope=="con"||scope=="ind")options.scopes={scope};else throw std::invalid_argument("--scope must be con, ind, or both");
    if(mode!="smart"&&mode!="full")throw std::invalid_argument("--mode must be smart or full");
    if(all)options.statements=std::nullopt;else{options.statements=std::vector<std::string>{};std::size_t begin=0;while(begin<=statements.size()){const auto end=statements.find(',',begin);auto item=statements.substr(begin,end==std::string::npos?end:end-begin);item.erase(std::remove_if(item.begin(),item.end(),[](unsigned char c){return std::isspace(c);}),item.end());if(!item.empty())options.statements->push_back(item);if(end==std::string::npos)break;begin=end+1;}}
    options.full_mode=force||mode=="full";const char* lake=std::getenv("TRADESWIFT_DATA_LAKE");options.destination_root=(lake&&*lake?lake:"data_lake");options.destination_root/="cvm/balancos_cia_aberta";
    const auto now=std::time(nullptr);std::tm local{};localtime_r(&now,&local);options.current_year=local.tm_year+1900;
    const auto result=tradeswift::cvm::run_balance_collector(options);
    std::cout<<std::left<<std::setw(5)<<"doc"<<std::setw(6)<<"ano"<<std::setw(10)<<"decisao"<<std::right<<std::setw(10)<<"zip"<<"  motivo\n";
    int todo=0;long long bytes=0;for(const auto& row:result.plan){std::cout<<std::left<<std::setw(5)<<row.doc<<std::setw(6)<<row.year<<std::setw(10)<<row.decision<<std::right<<std::setw(10)<<(row.zip_bytes?std::to_string(*row.zip_bytes):"?")<<"  "<<row.reason<<'\n';if(row.download){++todo;bytes+=row.zip_bytes.value_or(0);}}
    std::cout<<"-> "<<todo<<" pacote(s) a baixar (~"<<static_cast<long long>(bytes/1e6)<<" MB), "<<(result.plan.size()-todo)<<" em dia\n";
    if(!options.dry_run)std::cout<<"DOWNLOADED_PACKAGES="<<result.downloaded<<'\n';
    return 0;
  }catch(const std::exception& error){std::cerr<<"CVM balance collector: "<<error.what()<<'\n';return 2;}
}
