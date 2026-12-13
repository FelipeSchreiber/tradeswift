#include "mock_ohlcv.hpp"
#include <iostream>
#include <stdexcept>
#include <string>
int main(int argc,char** argv){try{
  if(argc!=3&&argc!=9)throw std::invalid_argument("Usage: mock-ohlcv <asset> <output-root> [n-days start-price seed annual-vol drift end-date]");
  const auto n=argc==9?static_cast<std::size_t>(std::stoull(argv[3])):500;
  const double start=argc==9?std::stod(argv[4]):20.0;const auto seed=argc==9?std::stoull(argv[5]):42ULL;
  const double vol=argc==9?std::stod(argv[6]):.30;const double drift=argc==9?std::stod(argv[7]):.05;
  const std::string end=argc==9?argv[8]:"";const auto path=tradeswift::etl::save_mock_ohlcv(argv[1],argv[2],n,start,seed,vol,drift,end);
  std::cout<<"mock OHLCV: "<<std::filesystem::absolute(path)<<'\n';return 0;
}catch(const std::exception& error){std::cerr<<"mock OHLCV: "<<error.what()<<'\n';return 2;}}
