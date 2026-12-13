#include "../cpp/cvm_balance_collector_archive.hpp"

#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main(){
  namespace fs=std::filesystem;const auto root=fs::temp_directory_path()/"tradeswift-balance-archive-test";
  fs::remove_all(root);fs::create_directories(root/"src"/"nested");fs::create_directories(root/"out");
  std::ofstream(root/"out"/"dfp_cia_aberta_2024.csv")<<"CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA\n111;2023-12-31;1;Old Company\n";
  std::ofstream(root/"out"/"dfp_cia_aberta_BPP_ind_2024.csv")<<"untouched";
  std::ofstream(root/"src"/"nested"/"dfp_cia_aberta_2024.csv")<<"CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA\n111;2023-12-31;1;Old Company\n222;2023-12-31;1;New Company\n";
  std::ofstream(root/"src"/"dfp_cia_aberta_BPA_con_2024.csv")<<"assets";
  std::ofstream(root/"src"/"dfp_cia_aberta_BPP_ind_2024.csv")<<"should not replace";
  const auto archive=root/"dfp.zip";const auto cmd="cd '"+(root/"src").string()+"' && zip -qr '"+archive.string()+"' .";assert(std::system(cmd.c_str())==0);
  const auto result=tradeswift::cvm::extract_wanted_balance_archive(archive,"DFP",2024,std::vector<std::string>{"BPA"},{"con"},root/"out",123,"etag","modified");
  assert(result&&result->members.size()==2&&result->zip_bytes==123);
  assert(result->diff=="+1 documento(s) novo(s)/reapresentado(s), +1 empresa(s) nova(s): New Company");
  std::ifstream assets(root/"out"/"dfp_cia_aberta_BPA_con_2024.csv");std::string data((std::istreambuf_iterator<char>(assets)),{});assert(data=="assets");
  std::ifstream bpp(root/"out"/"dfp_cia_aberta_BPP_ind_2024.csv");data.assign((std::istreambuf_iterator<char>(bpp)),{});assert(data=="untouched");
  const auto downloaded=tradeswift::cvm::download_balance_archive("file://"+archive.string(),"DFP",2024,std::vector<std::string>{"BPA"},{"con"},root/"downloaded");
  assert(downloaded&&downloaded->members.size()==2);
  assert(!fs::exists(root/"downloaded"/"DFP_cia_aberta_2024.zip.tmp"));
  assert(!tradeswift::cvm::download_balance_archive("file:///missing/dfp.zip","DFP",2024,std::vector<std::string>{"BPA"},{"con"},root/"failed"));
  assert(!fs::exists(root/"failed"/"DFP_cia_aberta_2024.zip.tmp"));
  fs::remove_all(root);std::cout<<"CVM balance collector archive tests passed\n";
}
