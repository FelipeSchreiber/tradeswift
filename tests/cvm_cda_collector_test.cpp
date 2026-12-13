#include "../cpp/cvm_cda_collector.hpp"

#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main(){
  namespace fs=std::filesystem;
  const auto root=fs::temp_directory_path()/"tradeswift-cvm-cda-collector-test";
  fs::remove_all(root);fs::create_directories(root);
  const auto jobs=tradeswift::cvm::plan_cda_archives(root,2023,2);
  assert(jobs.size()==20&&jobs.front().destination.filename()=="cda_fi_BLC_2_2005.csv");
  assert(jobs.back().url.substr(jobs.back().url.size()-17)=="cda_fi_202302.zip");
  {
    std::ofstream(root/"ignore.csv")<<"ignore";
    std::ofstream(root/"BLC_2_first.csv")<<"first block";
    std::ofstream(root/"BLC_2_second.csv")<<"second block";
  }
  const auto archive=root/"fixture.zip";
  const std::string zip_command="zip -q "+std::string("'")+archive.string()+"' 'ignore.csv' 'BLC_2_first.csv' 'BLC_2_second.csv'";
  const std::string cwd_command="cd '"+root.string()+"' && "+zip_command;
  assert(std::system(cwd_command.c_str())==0);
  const auto direct=root/"direct.csv";
  assert(tradeswift::cvm::extract_cda_block(archive,"BLC_2",direct));
  std::ifstream direct_file(direct);std::string content((std::istreambuf_iterator<char>(direct_file)),{});assert(content=="first block");
  const auto downloaded=root/"downloaded.csv";
  assert(tradeswift::cvm::download_and_extract_cda("file://"+archive.string(),downloaded));
  std::ifstream downloaded_file(downloaded);content.assign((std::istreambuf_iterator<char>(downloaded_file)),{});assert(content=="first block");
  assert(tradeswift::cvm::download_and_extract_cda("file:///missing/archive.zip",downloaded));
  assert(!fs::exists(downloaded.string()+".zip.tmp"));
  fs::remove_all(root);
  std::cout<<"CVM CDA collector tests passed\n";
}
