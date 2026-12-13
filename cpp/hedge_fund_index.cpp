#include "hedge_fund_index.hpp"
#include <algorithm>
#include <cmath>
#include <map>
#include <stdexcept>
namespace tradeswift::funds {
std::vector<NavReturn> calculate_nav_returns(const std::vector<NavObservation>&rows){std::map<std::string,std::optional<double>>previous;std::vector<NavReturn>out;out.reserve(rows.size());for(const auto&r:rows){double value=0;auto it=previous.find(r.fund);if(r.quota&&std::isfinite(*r.quota)&&it!=previous.end()&&it->second&&std::isfinite(*it->second)&&*it->second!=0)value=*r.quota / *it->second-1;out.push_back({r.fund,r.date,r.quota,value});if(r.quota&&std::isfinite(*r.quota))previous[r.fund]=r.quota;}return out;}
std::vector<FundReturn> calculate_ewma_volatility(std::vector<NavObservation> rows,
                                                  double lambda) {
  if (!(lambda > 0 && lambda < 1))
    throw std::invalid_argument("lambda_value must be between zero and one");
  std::stable_sort(rows.begin(), rows.end(), [](const auto& a, const auto& b) {
    return a.fund == b.fund ? a.date < b.date : a.fund < b.fund;
  });
  std::vector<FundReturn> out;
  out.reserve(rows.size());
  std::string fund;
  bool first = true;
  std::optional<double> previous;
  double numerator = 0, denominator = 0;
  for (const auto& row : rows) {
    if (first || row.fund != fund) {
      fund = row.fund;
      first = false;
      previous.reset();
      numerator = denominator = 0;
    }
    std::optional<double> daily;
    if (row.quota && std::isfinite(*row.quota)) {
      if (previous.has_value()) {
        const double prior = previous.value();
        if (prior != 0) daily = *row.quota / prior - 1;
      }
      previous = row.quota;
    } else if (previous.has_value()) {
      daily = 0.0;
    }
    std::optional<double> squared;
    if (daily.has_value()) squared = *daily * *daily;
    numerator *= lambda;
    denominator *= lambda;
    if (squared.has_value()) {
      numerator += squared.value();
      denominator += 1;
    }
    std::optional<double> volatility;
    if (denominator > 0)
      volatility = std::sqrt(std::max(0.0, numerator / denominator));
    out.push_back({row.fund, row.date, row.quota, daily, squared, volatility});
  }
  return out;
}
std::vector<IndexReturn> create_risk_parity_index(const std::vector<FundReturn>&rows){std::map<std::string,std::vector<const FundReturn*>>dates;for(const auto&r:rows)if(r.ewma_volatility&&*r.ewma_volatility>0&&std::isfinite(*r.ewma_volatility)&&r.daily_returns&&std::isfinite(*r.daily_returns))dates[r.date].push_back(&r);std::vector<IndexReturn>out;for(const auto&[date,group]:dates){double total=0;for(const auto*r:group)total+=1 / *r->ewma_volatility;double value=0;if(total>0&&std::isfinite(total))for(const auto*r:group)value+=*r->daily_returns*(1 / *r->ewma_volatility)/total;out.push_back({date,value});}return out;}
std::vector<IndexReturn> create_risk_parity_index_with_correlation(const std::vector<FundReturn>&rows){std::map<std::string,std::vector<const FundReturn*>>funds;for(const auto&r:rows)if(r.ewma_volatility&&*r.ewma_volatility>0&&std::isfinite(*r.ewma_volatility))funds[r.fund].push_back(&r);std::map<std::string,double>raw;double total=0;for(const auto&[fund,group]:funds){double mean=0;std::size_t n=0;for(auto*r:group){mean+=*r->ewma_volatility;++n;}mean/=n;if(mean>0&&std::isfinite(mean)){raw[fund]=1/mean;total+=1/mean;}}std::map<std::string,double>daily;for(const auto&r:rows){auto w=raw.find(r.fund);if(w!=raw.end()&&r.daily_returns&&std::isfinite(*r.daily_returns))daily[r.date]+=*r.daily_returns*w->second/total;}std::vector<IndexReturn>out;for(const auto&[date,value]:daily)out.push_back({date,value});return out;}
std::vector<EquityPoint> generate_equity_curve(const std::vector<IndexReturn>&input,double initial){auto rows=input;std::stable_sort(rows.begin(),rows.end(),[](const auto&a,const auto&b){return a.date<b.date;});std::vector<EquityPoint>out;out.reserve(rows.size());double equity=initial;for(const auto&r:rows){equity*=1+r.value;out.push_back({r.date,r.value,equity});}return out;}
}
