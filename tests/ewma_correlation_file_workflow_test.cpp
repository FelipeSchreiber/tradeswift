#include "../cpp/ewma_correlation_file_workflow.hpp"
#include "../cpp/csv.hpp"
#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iterator>
int main(){const std::filesystem::path f="tests/fixtures/ewma-correlation-workflow";const auto out=std::filesystem::temp_directory_path()/"tradeswift-ewma-correlation.csv";assert(tradeswift::indicators::process_ewma_correlation_csv(f/"left.csv",f/"right.csv",out,3)==8);std::ifstream efile(f/"reference.csv"),afile(out);const std::string es((std::istreambuf_iterator<char>(efile)),{}),as((std::istreambuf_iterator<char>(afile)),{});const auto e=tradeswift::parse_csv(es),a=tradeswift::parse_csv(as);assert(e.size()==a.size()&&e.front()==a.front());for(std::size_t i=1;i<e.size();++i){assert(e[i][0]==a[i][0]);assert(std::abs(std::stod(e[i][1])-std::stod(a[i][1]))<1e-9);}std::filesystem::remove(out);}
