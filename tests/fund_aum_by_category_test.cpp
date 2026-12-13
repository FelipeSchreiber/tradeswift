#include "../cpp/fund_aum_by_category.hpp"

#include <cassert>
#include <iostream>

int main() {
  const auto snapshots=tradeswift::funds::closing_snapshots({
      {"A","2024-01-02","FIF"},{"A","2024-01-31","FII"},{"B","2024-01-30","FIP"}});
  assert(snapshots.size()==2&&snapshots[0].date=="2024-01-30"&&snapshots[1].corrected_type=="FII");
  const auto attached=tradeswift::funds::attach_patrimony(snapshots,{{"A","2024-01-31","","",100.0}});
  assert(!attached[0].aum&&attached[1].aum==100.0);
  const auto cotas=tradeswift::funds::monthly_cotas_totals({
      {"A","2024-01-01","Cotas de Fundos",20.0},{"A","2024-01-20","cotas de fundos",10.0},
      {"B","2024-01-01","cotas de fundos",30.0},{"B","2024-01-01","ações",90.0}});
  assert(cotas.at({"A","2024-01"})==30.0);
  const std::vector<tradeswift::funds::AumCategoryRow> rows{
      {"A","2024-01","FIF","Feeder",true,100.0},
      {"B","2024-01","FIF","Principal (diversificado)",false,100.0},
      {"C","2024-01","FII","Master",false,50.0}};
  const auto feeders=tradeswift::funds::split_feeders_by_month(rows,cotas);
  assert(feeders.size()==3&&feeders[2].aum==70.0);
  const auto fofs=tradeswift::funds::split_fof_by_month(rows,cotas);
  assert(fofs.size()==4&&fofs[2].category=="FoF (diversificado)"&&fofs[2].aum==30.0&&fofs[3].aum==70.0);
  std::cout<<"Fund AUM category tests passed\n";
}
