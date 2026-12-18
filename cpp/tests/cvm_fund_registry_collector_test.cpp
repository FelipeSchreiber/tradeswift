#include "../cpp/cvm_fund_registry_collector.hpp"

#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main(){
  namespace fs=std::filesystem;const auto root=fs::temp_directory_path()/"tradeswift-cvm-registry-test";
  fs::remove_all(root);fs::create_directories(root/"archive_src"/"nested");
  std::ofstream(root/"archive_src"/"cad_fi_hist_classe.csv")<<"class history";
  std::ofstream(root/"archive_src"/"nested"/"registro.csv")<<"registry content";
  const auto archive=root/"registry.zip";
  const auto zip_command="cd '"+(root/"archive_src").string()+"' && zip -qr '"+archive.string()+"' .";
  assert(std::system(zip_command.c_str())==0);
  const std::string uri="file://"+archive.string();
  const auto history=root/"history",registry=root/"registry";
  assert(tradeswift::cvm::download_history_classes(uri,history));
  std::ifstream history_file(history/"cad_fi_hist_classe.csv");std::string data((std::istreambuf_iterator<char>(history_file)),{});assert(data=="class history");
  assert(tradeswift::cvm::download_consolidated_registry(uri,registry));
  std::ifstream registry_file(registry/"nested"/"registro.csv");data.assign((std::istreambuf_iterator<char>(registry_file)),{});assert(data=="registry content");
  assert(!fs::exists(history/"cad_fi_hist.zip.tmp")&&!fs::exists(registry/"registro_fundo_classe.zip.tmp"));
  fs::remove_all(root);std::cout<<"CVM fund registry collector tests passed\n";
}
