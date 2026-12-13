#include "../cpp/moving_average_file_workflow.hpp"
#include "../cpp/csv.hpp"
#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iterator>
int main(){const std::filesystem::path fixture="tests/fixtures/moving-average-workflow";const auto output=std::filesystem::temp_directory_path()/"tradeswift-ma-output.csv";assert(tradeswift::indicators::process_moving_average_csv(fixture/"prices.csv",output,2,4,3,6)==16);std::ifstream ef(fixture/"signals-reference.csv"),af(output);const std::string expected((std::istreambuf_iterator<char>(ef)),{}),actual((std::istreambuf_iterator<char>(af)),{});const auto e=tradeswift::parse_csv(expected),a=tradeswift::parse_csv(actual);assert(e.size()==a.size()&&e.front()==a.front()&&e.size()==17);for(std::size_t i=1;i<e.size();++i){assert(e[i][0]==a[i][0]);for(std::size_t j=1;j<e[i].size();++j){if(e[i][j].empty())assert(a[i][j].empty());else assert(std::abs(std::stod(e[i][j])-std::stod(a[i][j]))<1e-11);}}std::filesystem::remove(output);}
