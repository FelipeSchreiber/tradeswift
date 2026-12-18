#include "daily_ohlc_files.hpp"
#include <iostream>
#include <stdexcept>
int main(int argc,char**argv){try{if(argc!=3)throw std::invalid_argument("Usage: daily-ohlc <intraday.csv> <daily.csv>");auto bars=tradeswift::etl::aggregate_daily_ohlc_csv(argv[1],argv[2]);std::cout<<"daily OHLC: "<<bars.size()<<" rows written to "<<argv[2]<<'\n';return 0;}catch(const std::exception&e){std::cerr<<"Daily OHLC: "<<e.what()<<'\n';return 2;}}
