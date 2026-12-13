#include "backtest_csv_files.hpp"

#include <iostream>
#include <stdexcept>

int main(int argc,char** argv){try{if(argc<3||argc>4)throw std::invalid_argument("Usage: backtest-csv <price.csv> <signal.csv> [output.csv]");const auto rows=tradeswift::backtest::run_csv(argv[1],argv[2]);if(argc==4)tradeswift::backtest::write_csv(argv[3],rows);std::cout<<"backtest: "<<rows.size()<<" períodos, retorno final ";if(rows.empty())std::cout<<"n/a\n";else std::cout<<(rows.back().cumulative_return-1)<<'\n';return 0;}catch(const std::exception& error){std::cerr<<"Backtest: "<<error.what()<<'\n';return 2;}}
