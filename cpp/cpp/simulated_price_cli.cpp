#include "simulated_price_files.hpp"
#include <iostream>
#include <stdexcept>
int main(int argc,char** argv){try{if(argc!=2)throw std::invalid_argument("Usage: simulated-prices <output-price-directory>");for(const auto& path:tradeswift::etl::generate_default_simulated_price_set(argv[1]))std::cout<<"synthetic prices written to "<<path<<'\n';return 0;}catch(const std::exception& error){std::cerr<<"simulated prices: "<<error.what()<<'\n';return 2;}}
