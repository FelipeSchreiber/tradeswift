#include "ewma_volatility_files.hpp"
#include <iostream>
#include <stdexcept>
#include <string>
int main(int argc,char** argv){try{
  if((argc==5||argc==6)&&std::string(argv[1])=="--asset"){
    const int span=argc==6?std::stoi(argv[5]):30;auto rows=tradeswift::indicators::ewma_volatility_asset(argv[2],argv[3],argv[4],span);
    std::cout<<"EWMA volatility: "<<rows.size()<<" rows written for "<<argv[4]<<'\n';return 0;
  }
  if(argc!=3&&argc!=4)throw std::invalid_argument("Usage: ewma-volatility <price.csv> <output.csv> [span] | ewma-volatility --asset <price-dir> <signal-dir> <asset> [span]");
  const int span=argc==4?std::stoi(argv[3]):30;auto rows=tradeswift::indicators::ewma_volatility_csv(argv[1],argv[2],span);
  std::cout<<"EWMA volatility: "<<rows.size()<<" rows written to "<<argv[2]<<'\n';return 0;
}catch(const std::exception& error){std::cerr<<"EWMA volatility: "<<error.what()<<'\n';return 2;}}
