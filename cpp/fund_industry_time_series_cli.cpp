#include "fund_industry_time_series.hpp"

#include <cstdlib>
#include <iostream>
#include <stdexcept>

int main(int argc,char** argv){try{if(argc>3)throw std::invalid_argument("Usage: [registro_fundo.csv] [time_series.csv]");const char* lake=std::getenv("TRADESWIFT_DATA_LAKE");const auto dir=std::filesystem::path(lake&&*lake?lake:"data_lake")/"cvm/assets_industry_consolidated";const auto input=argc>1?std::filesystem::path(argv[1]):dir/"registro_fundo.csv";const auto output=argc>2?std::filesystem::path(argv[2]):dir/"time_series.csv";if(!tradeswift::funds::update_fund_industry_series_if_stale(input,output))std::cout<<"time_series.csv atualizado hoje; mantendo arquivo existente.\n";return 0;}catch(const std::exception& error){std::cerr<<"Fund industry time series: "<<error.what()<<'\n';return 2;}}
