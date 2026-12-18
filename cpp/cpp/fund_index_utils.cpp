#include "fund_index_utils.hpp"

#include <cmath>
#include <map>
#include <set>
#include <stdexcept>

namespace tradeswift::funds {
namespace {
struct DailyAggregate { double weight=0.0, weighted_return=0.0; };
}

std::vector<IndexPoint> generate_weighted_index(const std::vector<QuotaRow>& rows,
                                                const std::string& start_day,
                                                const std::set<std::string>& cnpjs,
                                                bool equal_risk) {
  if(equal_risk) throw std::logic_error("equal_risk index is under development");
  std::map<std::string,std::optional<double>> previous;
  std::map<std::string,DailyAggregate> daily;
  for(const auto& row:rows){
    if(row.date<=start_day||(!cnpjs.empty()&&cnpjs.find(row.cnpj)==cnpjs.end()))continue;
    const auto prior=previous.find(row.cnpj);
    const std::optional<double> last=prior==previous.end()?std::nullopt:prior->second;
    std::optional<double> effective=row.quota;
    if(!effective||std::isnan(*effective))effective=last;
    std::optional<double> change;
    if(last&&effective)change=*effective / *last - 1.0;
    if(row.quota&&!std::isnan(*row.quota))previous[row.cnpj]=row.quota;
    auto& aggregate=daily[row.date];
    if(row.aum&&!std::isnan(*row.aum)){
      aggregate.weight+=*row.aum;
      if(change&&!std::isnan(*change))aggregate.weighted_return+=*change * *row.aum;
    }
  }
  std::vector<IndexPoint> result;
  double cumulative=1.0;
  for(const auto& [date,aggregate]:daily){
    const double change=aggregate.weight==0.0?std::nan(""):aggregate.weighted_return/aggregate.weight;
    double same_base=std::nan("");
    if(!std::isnan(change)){cumulative*=1.0+change;same_base=cumulative-1.0;}
    result.push_back({date,change,same_base});
  }
  return result;
}

std::vector<FundNavRow> master_adjusted_rows(const std::vector<FundNavRow>& rows) {
  std::set<int> master_ids;
  for(const auto& row:rows)if(row.master_reference)master_ids.insert(*row.master_reference);
  std::vector<const FundNavRow*> selected;
  for(const auto& row:rows)if(master_ids.find(row.id)!=master_ids.end()||row.quant_fund)selected.push_back(&row);
  std::vector<FundNavRow> result;
  for(const auto* row:selected){
    std::optional<double> aum=row->aum;
    if(row->master_reference)for(const auto* master:selected){
      if(master->id==*row->master_reference&&master->date==row->date){aum=master->aum;break;}
    }
    if(master_ids.find(row->id)==master_ids.end())result.push_back({row->cnpj,row->id,row->master_reference,row->quant_fund,row->date,row->quota,aum});
  }
  return result;
}

std::vector<IndexPoint> quant_feeder_index(const std::vector<FundNavRow>& rows,
                                           const std::string& baseline_date) {
  std::vector<QuotaRow> selected;
  for(const auto& row:rows)if(row.quant_fund)selected.push_back({row.cnpj,row.date,row.quota,row.aum});
  return generate_weighted_index(selected,baseline_date);
}

std::vector<IndexPoint> quant_master_index(const std::vector<FundNavRow>& rows,
                                           const std::string& baseline_date) {
  std::vector<QuotaRow> selected;
  for(const auto& row:master_adjusted_rows(rows))selected.push_back({row.cnpj,row.date,row.quota,row.aum});
  return generate_weighted_index(selected,baseline_date);
}
}
