#include "../cpp/cvm_open_fund_data_files.hpp"

#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>

int main(){
  namespace fs=std::filesystem;const auto root=fs::temp_directory_path()/"tradeswift-open-fund-files-test";
  fs::remove_all(root);fs::create_directories(root);
  std::ofstream(root/"inf_diario_fi_2020.csv")<<"CNPJ_FUNDO;DT_COMPTC;VL_QUOTA;CNPJ_FUNDO_CLASSE\n;2020-01-02;1.25;class-1\n";
  std::ofstream(root/"inf_diario_fi_2025.csv")<<"CNPJ_FUNDO;DT_COMPTC;VL_PATRIM_LIQ;CNPJ_FUNDO_CLASSE\nfund-2;2025-05-01;500;\n";
  std::ofstream(root/"inf_diario_fi_2019.csv")<<"CNPJ_FUNDO;DT_COMPTC;CNPJ_FUNDO_CLASSE\nignored;2019-01-01;x\n";
  const auto data=tradeswift::cvm::gather_open_fund_data(root);
  assert(data.rows.size()==2&&data.columns.size()==5);
  assert(data.rows[0].at("CNPJ_FUNDO")==std::optional<std::string>("class-1"));
  assert(data.rows[0].at("VL_PATRIM_LIQ")==std::nullopt);
  const auto output=root/"combined_data.csv";tradeswift::cvm::write_open_fund_data(output,data);
  std::ifstream file(output);const std::string saved((std::istreambuf_iterator<char>(file)),{});
  assert(saved.find("CNPJ_FUNDO,DT_COMPTC,VL_QUOTA,CNPJ_FUNDO_CLASSE,VL_PATRIM_LIQ") == 0);
  assert(saved.find("ignored")==std::string::npos&&saved.find("class-1")!=std::string::npos);
  fs::remove_all(root);std::cout<<"CVM open-fund data aggregation tests passed\n";
}
