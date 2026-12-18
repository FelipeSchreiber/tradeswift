#include "quant_hedge_fund_index_files.hpp"
#include <iostream>
#include <stdexcept>
int main(int argc,char** argv){try{if(argc!=5)throw std::invalid_argument("Usage: quant-hedge-fund-index <funds.csv> <combined_data.csv> <fund-returns.csv> <index.csv>");auto r=tradeswift::funds::run_quant_hedge_fund_index_csv(argv[1],argv[2],argv[3],argv[4]);std::cout<<"quant hedge-fund index: "<<r.fund_rows<<" fund rows and "<<r.index_rows<<" index rows written\n";return 0;}catch(const std::exception&e){std::cerr<<"quant hedge-fund index: "<<e.what()<<'\n';return 2;}}
