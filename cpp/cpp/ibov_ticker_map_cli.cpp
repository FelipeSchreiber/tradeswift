#include "ibov_ticker_map.hpp"
#include <cstdlib>
#include <filesystem>
#include <iostream>
int main(){try{const char*lake_env=std::getenv("TRADESWIFT_DATA_LAKE");const std::filesystem::path lake=lake_env&&*lake_env?lake_env:"data_lake";const char*ibov_env=std::getenv("TRADESWIFT_IBOV_DIR");const auto ibov=ibov_env&&*ibov_env?std::filesystem::path(ibov_env):lake/"b3"/"ibov";const auto fca=lake/"cvm"/"fca_cia_aberta";const char*override_env=std::getenv("TRADESWIFT_IBOV_OVERRIDES");const auto overrides=override_env&&*override_env?std::filesystem::path(override_env):std::filesystem::path("data/processors/ibov/ticker_overrides.csv");std::cout<<"ibov_ticker_map -> "<<tradeswift::build_ibov_ticker_map(ibov,fca,overrides)<<'\n';return 0;}catch(const std::exception&e){std::cerr<<"ibov ticker map failed: "<<e.what()<<'\n';return 1;}}
