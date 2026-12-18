#include "../cpp/fund_industry_time_series.hpp"

#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main(){
  namespace fs=std::filesystem;const auto root=fs::temp_directory_path()/"tradeswift-fund-industry-series-test";fs::remove_all(root);fs::create_directories(root);
  const auto input=root/"registro_fundo.csv";std::ofstream(input)<<"CNPJ_Fundo;Data_Registro;Data_Cancelamento\n1;2024-01-01;2024-01-04\n2;2024-01-02;\n3;2024-01-02;2024-01-02\n";
  const auto rows=tradeswift::funds::build_fund_industry_series(input);assert(rows.size()==4);assert(rows[0].date=="2024-01-01"&&rows[0].active_funds==1);assert(rows[1].active_funds==2&&rows[2].active_funds==2&&rows[3].active_funds==1);
  const auto output=root/"time_series.csv";assert(tradeswift::funds::update_fund_industry_series_if_stale(input,output));std::ifstream file(output);const std::string csv((std::istreambuf_iterator<char>(file)),{});assert(csv==",0\n2024-01-01,1\n2024-01-02,2\n2024-01-03,2\n2024-01-04,1\n");assert(!tradeswift::funds::update_fund_industry_series_if_stale(input,output));
  fs::remove_all(root);std::cout<<"Fund industry time-series tests passed\n";
}
