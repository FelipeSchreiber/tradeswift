#include "../cpp/carry_ratio_file_workflow.hpp"
#include "../cpp/csv.hpp"
#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iterator>
int main(){const std::filesystem::path fixture="tests/fixtures/carry-ratio";const auto output=std::filesystem::temp_directory_path()/"tradeswift-carry-ratio.csv";assert(tradeswift::indicators::process_carry_ratio_csv(fixture/"cdi.csv",fixture/"volatility.csv",output)==6);std::ifstream ef(fixture/"reference.csv"),af(output);const std::string expected((std::istreambuf_iterator<char>(ef)),{}),actual((std::istreambuf_iterator<char>(af)),{});const auto e=tradeswift::parse_csv(expected),a=tradeswift::parse_csv(actual);assert(e.size()==a.size()&&e.front()==a.front());for(std::size_t i=1;i<e.size();++i){assert(e[i][0]==a[i][0]);for(std::size_t j=1;j<e[i].size();++j)assert(std::abs(std::stod(e[i][j])-std::stod(a[i][j]))<1e-12);}std::filesystem::remove(output);}
