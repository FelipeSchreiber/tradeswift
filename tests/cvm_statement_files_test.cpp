#include "../cpp/cvm_statement_files.hpp"

#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>

int main(){
  namespace fs=std::filesystem;
  const auto root=fs::temp_directory_path()/"tradeswift-cvm-statement-files-test";
  fs::remove_all(root);fs::create_directories(root/"DFP");
  {
    std::ofstream file(root/"DFP"/"dfp_cia_aberta_BPA_con_2024.csv",std::ios::binary);
    file<<"CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA;CD_CVM;ESCALA_MOEDA;ORDEM_EXERC;DT_FIM_EXERC;CD_CONTA;DS_CONTA;VL_CONTA;ST_CONTA_FIXA\n";
    file<<"123;2024-04-01;1;Companhia ";file.put(static_cast<char>(0xC1));file<<"rvore;42;MIL;ÚLTIMO;2024-03-31;1.01;Ativo circulante;2;S\n";
  }
  {
    std::ofstream file(root/"DFP"/"dfp_cia_aberta_DRE_con_2024.csv",std::ios::binary);
    file<<"CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA;CD_CVM;ESCALA_MOEDA;ORDEM_EXERC;DT_INI_EXERC;DT_FIM_EXERC;CD_CONTA;DS_CONTA;VL_CONTA\n";
    file<<"123;2024-04-01;1;Company;42;UNIDADE;ÚLTIMO;2023-01-01;2023-12-31;3.01;Receita de venda;100\n";
  }
  const auto balance=tradeswift::cvm::load_balance_sheets(root);
  assert(balance.size()==1&&balance[0].value==2000&&balance[0].company_name=="Companhia Árvore");
  const auto income=tradeswift::cvm::load_income_statements(root);
  assert(income.size()==1&&income[0].item=="receita"&&income[0].ytd==100);
  const auto output=root/"processed";tradeswift::cvm::write_balance_sheets(output,balance);tradeswift::cvm::write_income_statements(output,income);
  assert(fs::exists(output/"bp_timeseries.csv")&&fs::exists(output/"bp_companies.csv")&&fs::exists(output/"dre_timeseries.csv"));
  const auto cli_output=root/"cli-output";const auto raw_arg="'"+root.string()+"'",out_arg="'"+cli_output.string()+"'";
  assert(std::system(("./build/cvm-statement-processor balance "+raw_arg+" "+out_arg).c_str())==0);
  assert(std::system(("./build/cvm-statement-processor income "+raw_arg+" "+out_arg).c_str())==0);
  assert(fs::exists(cli_output/"bp_timeseries.csv")&&fs::exists(cli_output/"dre_timeseries.csv"));
  fs::remove_all(root);
  std::cout<<"CVM statement file adapter tests passed\n";
}
