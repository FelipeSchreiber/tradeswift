#include "../cpp/cvm_fca_collector.hpp"

#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main(){
  namespace fs=std::filesystem;const auto root=fs::temp_directory_path()/"tradeswift-cvm-fca-test";
  fs::remove_all(root);fs::create_directories(root/"src"/"nested");
  std::ofstream(root/"src"/"nested"/"fca_cia_aberta_valor_mobiliario_2024.csv")<<"tickers";
  std::ofstream(root/"src"/"fca_cia_aberta_geral_2024.csv")<<"companies";
  std::ofstream(root/"src"/"fca_cia_aberta_geral_2023.csv")<<"old";
  const auto archive=root/"fca.zip";
  const auto zip_command="cd '"+(root/"src").string()+"' && zip -qr '"+archive.string()+"' .";
  assert(std::system(zip_command.c_str())==0);
  const auto result=tradeswift::cvm::download_fca_year_from("file://"+archive.string(),2024,root/"out");
  assert(result.size()==2);
  std::ifstream ticker(root/"out"/"fca_cia_aberta_valor_mobiliario_2024.csv");
  std::string text((std::istreambuf_iterator<char>(ticker)),{});assert(text=="tickers");
  assert(tradeswift::cvm::fca_archive_url(2024)=="https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/FCA/DADOS/fca_cia_aberta_2024.zip");
  assert(tradeswift::cvm::download_fca(0,2024,root/"empty")==0);
  fs::remove_all(root);std::cout<<"CVM FCA collector tests passed\n";
}
