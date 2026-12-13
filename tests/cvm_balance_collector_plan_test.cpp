#include "../cpp/cvm_balance_collector_plan.hpp"

#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>

int main(){
  namespace fs=std::filesystem;using namespace tradeswift::cvm;
  const auto root=fs::temp_directory_path()/"tradeswift-balance-plan-test";fs::remove_all(root);fs::create_directories(root/"DFP");
  const auto out=root/"DFP";
  for(int y=2019;y<=2025;++y){std::ofstream(out/balance_index_name("DFP",y))<<"index";if(y!=2024)std::ofstream(out/("dfp_cia_aberta_BPA_con_"+std::to_string(y)+".csv"))<<"data";}
  fs::last_write_time(out/"dfp_cia_aberta_2022.csv",fs::file_time_type::clock::now());
  fs::last_write_time(out/"dfp_cia_aberta_2023.csv",fs::file_time_type::clock::now());
  BalanceRemoteMap remote;
  remote["DFP"][2019]=BalanceRemoteMetadata{100,"","Wed, 01 Jan 2020 00:00:00 GMT"};
  remote["DFP"][2020]=BalanceRemoteMetadata{200,"","Wed, 01 Jan 2020 00:00:00 GMT"};
  remote["DFP"][2021]=std::nullopt;
  remote["DFP"][2022]=BalanceRemoteMetadata{100,"","Mon, 01 Jan 2024 00:00:00 GMT"};
  remote["DFP"][2023]=BalanceRemoteMetadata{100,"","Wed, 01 Jan 2031 00:00:00 GMT"};
  remote["DFP"][2024]=BalanceRemoteMetadata{100,"","Mon, 01 Jan 2024 00:00:00 GMT"};
  remote["DFP"][2025]=BalanceRemoteMetadata{100,"","Wed, 01 Jan 2025 00:00:00 GMT"};
  BalanceManifestMap manifest;manifest["DFP"][2019]=100;manifest["DFP"][2020]=100;
  auto rows=plan_balance_downloads({"DFP"},{{"DFP",{2019,2020,2021,2022,2023,2024,2025,2026}}},root,2019,2026,
      std::vector<std::string>{"BPA"},{"con"},remote,manifest,2026,2,false);
  assert(rows.size()==8);
  const std::vector<std::string> expected={"skip","changed","skip","adopt","changed","missing","refresh","new"};
  for(std::size_t i=0;i<expected.size();++i)assert(rows[i].decision==expected[i]);
  const auto full=plan_balance_downloads({"DFP"},{{"DFP",{2024}}},root,2024,2024,std::vector<std::string>{"BPA"},{"con"},{},{},2026,2,true);
  assert(full.front().decision=="full");
  assert(balance_zip_url("itr",2024)=="https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/ITR/DADOS/itr_cia_aberta_2024.zip");
  assert(balance_wanted_member("nested/dfp_cia_aberta_BPA_con_2024.csv","DFP",2024,std::vector<std::string>{"BPA"},{"con"}));
  fs::remove_all(root);std::cout<<"CVM balance collector plan tests passed\n";
}
