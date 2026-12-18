#include "cvm_daily_informe.hpp"
#include <iostream>
#include <stdexcept>
int main(int argc,char** argv){try{
  if(argc<2||argc>4)throw std::invalid_argument("Usage: cvm-daily-informe <extract-dir> [--full | --truncate-after YYYY-MM-DD]");
  bool full=false;std::optional<std::string> cutoff;
  if(argc==3&&std::string(argv[2])=="--full")full=true;
  else if(argc==4&&std::string(argv[2])=="--truncate-after")cutoff=argv[3];
  else if(argc!=2)throw std::invalid_argument("Usage: cvm-daily-informe <extract-dir> [--full | --truncate-after YYYY-MM-DD]");
  const auto r=tradeswift::cvm::run_daily_informe_collector(argv[1],full,cutoff);
  std::cout<<"CVM daily informe: downloaded="<<r.downloads<<", appended="<<r.appended<<", kept="<<r.kept<<", dropped="<<r.dropped<<'\n';return 0;
}catch(const std::exception& error){std::cerr<<"CVM daily informe: "<<error.what()<<'\n';return 2;}}
