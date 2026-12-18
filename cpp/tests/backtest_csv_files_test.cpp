#include "../cpp/backtest_csv_files.hpp"

#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main(){
  namespace fs=std::filesystem;const auto root=fs::temp_directory_path()/"tradeswift-backtest-csv-files-test";fs::remove_all(root);fs::create_directories(root);
  const auto prices=root/"prices.csv",signals=root/"signals.csv";
  std::ofstream(prices)<<"date,C\n2024-01-01,100\n2024-01-02,110\n2024-01-02,120\n";
  std::ofstream(signals)<<"date,signal,C,returns\n2024-01-01,1,100,0\n2024-01-02,-1,110,0.1\n2024-01-02,0,110,0.1\n";
  const auto result=tradeswift::backtest::run_csv(prices,signals);assert(result.size()==4);assert(result[0].position==1&&std::abs(result[0].strategy_return-.1)<1e-12);assert(std::abs(result.back().cumulative_return-1.1)<1e-12);
  const auto output=root/"out"/"results.csv";tradeswift::backtest::write_csv(output,result);std::ifstream file(output);std::string header;std::getline(file,header);assert(header=="date,C,position,Market_Return,strategy_Return,cumulative_Return");
  fs::remove_all(root);std::cout<<"Backtest CSV adapter tests passed\n";
}
