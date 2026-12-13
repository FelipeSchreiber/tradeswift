#include "technical_indicators.hpp"
#include "ewma_volatility.hpp"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace tradeswift::technical_indicators {

std::vector<int> create_signal_column(const std::vector<double>& values,
                                      double threshold,
                                      double distance_to_zero){
  std::vector<int> signals(values.size(),0);
  for(std::size_t i=0;i<values.size();++i){
    if(values[i]>threshold+distance_to_zero)signals[i]=1;
    else if(values[i]<threshold-distance_to_zero)signals[i]=-1;
  }
  return signals;
}

std::vector<double> rsi(const std::vector<double>& close, std::size_t window) {
  if (window == 0) throw std::invalid_argument("window must be positive");
  std::vector<double> gain(close.size(), 0), loss(close.size(), 0);
  std::vector<double> result(close.size(), std::numeric_limits<double>::quiet_NaN());
  // pandas diff() yields NaN at row zero, then where(condition, 0) maps it to zero.
  for (std::size_t i=1; i<close.size(); ++i) {
    const double delta=close[i]-close[i-1];
    if (delta>0) gain[i]=delta;
    else if (delta<0) loss[i]=-delta;
  }
  for (std::size_t i=window-1; i<close.size(); ++i) {
    double average_gain=0, average_loss=0;
    for (std::size_t j=i-window+1; j<=i; ++j) {
      average_gain+=gain[j]/static_cast<double>(window);
      average_loss+=loss[j]/static_cast<double>(window);
    }
    const double relative_strength=average_gain/average_loss;
    result[i]=100-100/(1+relative_strength);
  }
  return result;
}

std::vector<int> rsi_signals(const std::vector<double>& values,double low,double high) {
  std::vector<int> signal(values.size(),0);
  for(std::size_t i=1;i<values.size();++i){
    if(values[i]<low&&values[i-1]>=low)signal[i]=1;
    else if(values[i]>high&&values[i-1]<=high)signal[i]=-1;
  }
  return signal;
}

namespace {
std::vector<double> rolling_mean(const std::vector<double>& values,std::size_t window){
  std::vector<double> out(values.size(),std::numeric_limits<double>::quiet_NaN());
  for(std::size_t i=window-1;i<values.size();++i){double sum=0;for(std::size_t j=i-window+1;j<=i;++j)sum+=values[j]/static_cast<double>(window);out[i]=sum;}return out;
}
std::vector<double> make_band(const std::vector<double>& mean,const std::vector<double>& deviation,double multiple){
  std::vector<double> out(mean.size());for(std::size_t i=0;i<out.size();++i)out[i]=mean[i]+deviation[i]*multiple;return out;
}
}

BollingerResult bollinger(const std::vector<double>& close,std::size_t window,double num_std){
  if(window==0)throw std::invalid_argument("window must be positive");
  BollingerResult out;out.middle.assign(close.size(),std::numeric_limits<double>::quiet_NaN());out.rolling_std=out.middle;out.bb_signal=out.middle;
  for(std::size_t i=window-1;i<close.size();++i){
    double mean=0;for(std::size_t j=i-window+1;j<=i;++j)mean+=close[j]/static_cast<double>(window);out.middle[i]=mean;
    double ss=0;for(std::size_t j=i-window+1;j<=i;++j){double d=close[j]-mean;ss+=d*d;}
    out.rolling_std[i]=window>1?std::sqrt(ss/static_cast<double>(window-1)):std::numeric_limits<double>::quiet_NaN();
    out.bb_signal[i]=(close[i]-mean)/(out.rolling_std[i]*num_std);
  }
  out.upper=make_band(out.middle,out.rolling_std,num_std);out.lower=make_band(out.middle,out.rolling_std,-num_std);
  for(double level:{.5,1.0,1.5,2.5,num_std})out.bands[level]={make_band(out.middle,out.rolling_std,level),make_band(out.middle,out.rolling_std,-level)};
  return out;
}

std::vector<int> bollinger_signals(const std::vector<double>& close,const std::vector<double>& upper,const std::vector<double>& lower){
  if(close.size()!=upper.size()||close.size()!=lower.size())throw std::invalid_argument("close and band arrays must have equal lengths");
  std::vector<int> signal(close.size(),0);for(std::size_t i=0;i<signal.size();++i){if(close[i]<lower[i])signal[i]=1;else if(close[i]>upper[i])signal[i]=-1;}return signal;
}

MovingAverageResult moving_average(const std::vector<double>& close,std::size_t fast_window,std::size_t slow_window){
  if(fast_window==0||slow_window==0)throw std::invalid_argument("windows must be positive");
  MovingAverageResult out;out.fast=rolling_mean(close,fast_window);out.slow=rolling_mean(close,slow_window);out.difference.resize(close.size());
  for(std::size_t i=0;i<close.size();++i) out.difference[i]=out.fast[i]-out.slow[i];
  return out;
}

std::vector<int> moving_average_signals(std::size_t size){return std::vector<int>(size,0);}

namespace {
std::vector<double> ewm(const std::vector<double>& values,std::size_t span){
  const double alpha=2.0/(static_cast<double>(span)+1),factor=1-alpha;
  std::vector<double> out(values.size(),std::numeric_limits<double>::quiet_NaN());
  double mean=std::numeric_limits<double>::quiet_NaN(),old_weight=1;
  for(std::size_t i=0;i<values.size();++i){
    const double value=values[i];
    if(std::isnan(mean)){if(!std::isnan(value)){mean=value;out[i]=mean;}continue;}
    old_weight*=factor;
    if(!std::isnan(value)){mean=(old_weight*mean+alpha*value)/(old_weight+alpha);old_weight=1;out[i]=mean;}
  }
  return out;
}
std::vector<int> cross_series(const std::vector<double>& left,const std::vector<double>& right){
  if(left.size()!=right.size())throw std::invalid_argument("series lengths must match");
  std::vector<int> out(left.size(),0);
  for(std::size_t i=1;i<left.size();++i){if(left[i]>right[i]&&left[i-1]<=right[i-1])out[i]=1;else if(left[i]<right[i]&&left[i-1]>=right[i-1])out[i]=-1;}return out;
}
}

MacdResult macd(const std::vector<double>& close,std::size_t short_window,std::size_t long_window,std::size_t signal_window){
  if(short_window==0||long_window==0||signal_window==0)throw std::invalid_argument("EMA spans must be positive");
  MacdResult out;out.fast_ema=ewm(close,short_window);out.slow_ema=ewm(close,long_window);out.line.resize(close.size());
  for(std::size_t i=0;i<close.size();++i)out.line[i]=out.fast_ema[i]-out.slow_ema[i];
  out.signal_line=ewm(out.line,signal_window);out.histogram.resize(close.size());
  for(std::size_t i=0;i<close.size();++i) out.histogram[i]=out.line[i]-out.signal_line[i];
  return out;
}

std::vector<int> macd_signals(const std::vector<double>& values){
  std::vector<int> out(values.size(),0);for(std::size_t i=1;i<values.size();++i){if(values[i]>0&&values[i-1]<=0)out[i]=1;else if(values[i]<0&&values[i-1]>=0)out[i]=-1;}return out;
}

StochasticResult stochastic(const std::vector<double>& high,const std::vector<double>& low,const std::vector<double>& close,std::size_t k_window,std::size_t d_window){
  if(high.size()!=low.size()||high.size()!=close.size()||k_window==0||d_window==0)throw std::invalid_argument("high, low, close and windows are required");
  StochasticResult out;out.percent_k.assign(close.size(),std::numeric_limits<double>::quiet_NaN());
  for(std::size_t i=k_window-1;i<close.size();++i){double lo=std::numeric_limits<double>::infinity(),hi=-std::numeric_limits<double>::infinity();for(std::size_t j=i-k_window+1;j<=i;++j){lo=std::min(lo,low[j]);hi=std::max(hi,high[j]);}out.percent_k[i]=(close[i]-lo)/(hi-lo)*100;}
  out.percent_d=rolling_mean(out.percent_k,d_window);out.stochastic_signal.resize(close.size());
  for(std::size_t i=0;i<close.size();++i)out.stochastic_signal[i]=out.percent_k[i]>out.percent_d[i]?100-out.percent_k[i]:out.percent_k[i]<out.percent_d[i]?-out.percent_k[i]:0;
  return out;
}
std::vector<int> stochastic_signals(const std::vector<double>& k,const std::vector<double>& d){return cross_series(k,d);}

CciResult cci(const std::vector<double>& high,const std::vector<double>& low,const std::vector<double>& close,std::size_t window){
  if(high.size()!=low.size()||high.size()!=close.size()||window==0)throw std::invalid_argument("high, low, close and window are required");
  CciResult out;out.typical_price.resize(close.size());out.cci.assign(close.size(),std::numeric_limits<double>::quiet_NaN());
  for(std::size_t i=0;i<close.size();++i)out.typical_price[i]=(high[i]+low[i]+close[i])/3;
  for(std::size_t i=window-1;i<close.size();++i){double mean=0;for(std::size_t j=i-window+1;j<=i;++j)mean+=out.typical_price[j]/static_cast<double>(window);double mad=0;for(std::size_t j=i-window+1;j<=i;++j)mad+=std::abs(out.typical_price[j]-mean)/static_cast<double>(window);out.cci[i]=(out.typical_price[i]-mean)/(.015*mad);}
  return out;
}
std::vector<int> cci_signals(const std::vector<double>& values,double threshold){
  std::vector<int> out(values.size(),0);for(std::size_t i=1;i<values.size();++i){if(values[i]>-threshold&&values[i-1]<=-threshold)out[i]=1;else if(values[i]<threshold&&values[i-1]>=threshold)out[i]=-1;}return out;
}

namespace {
std::vector<double> rolling_sum(const std::vector<double>& values,std::size_t window){
  std::vector<double> out(values.size(),std::numeric_limits<double>::quiet_NaN());
  for(std::size_t i=0;i<values.size();++i){double sum=0;std::size_t count=0;const std::size_t begin=i+1>window?i+1-window:0;for(std::size_t j=begin;j<=i;++j)if(!std::isnan(values[j])){sum+=values[j];++count;}if(count)out[i]=sum;}
  return out;
}
std::vector<double> rolling_mean_min_one(const std::vector<double>& values,std::size_t window){
  std::vector<double> out(values.size(),std::numeric_limits<double>::quiet_NaN());
  for(std::size_t i=0;i<values.size();++i){double sum=0;std::size_t count=0;const std::size_t begin=i+1>window?i+1-window:0;for(std::size_t j=begin;j<=i;++j)if(!std::isnan(values[j])){sum+=values[j];++count;}if(count)out[i]=sum/count;}
  return out;
}
}

AdxResult adx(const std::vector<double>& high,const std::vector<double>& low,const std::vector<double>& close,std::size_t window){
  if(high.size()!=low.size()||high.size()!=close.size()||window==0)throw std::invalid_argument("high, low, close and window are required");
  const auto n=close.size();std::vector<double> plus(n,0),minus(n,0),tr(n,std::numeric_limits<double>::quiet_NaN());
  for(std::size_t i=1;i<n;++i){double up=high[i]-high[i-1],down=low[i-1]-low[i];if(up>down&&up>0)plus[i]=up;if(down>up&&down>0)minus[i]=down;tr[i]=std::max({high[i]-low[i],std::abs(high[i]-close[i-1]),std::abs(low[i]-close[i-1])});}
  auto st=rolling_sum(tr,window),sp=rolling_sum(plus,window),sm=rolling_sum(minus,window);std::vector<double> pdi(n),mdi(n),dx(n,std::numeric_limits<double>::quiet_NaN());
  for(std::size_t i=0;i<n;++i){pdi[i]=100*sp[i]/st[i];mdi[i]=100*sm[i]/st[i];dx[i]=100*std::abs((pdi[i]-mdi[i])/(pdi[i]+mdi[i]));}
  auto smooth=rolling_mean_min_one(dx,window);std::vector<double> signal(n);for(std::size_t i=0;i<n;++i)signal[i]=pdi[i]>mdi[i]?smooth[i]:-smooth[i];
  return {std::move(pdi),std::move(mdi),std::move(smooth),std::move(signal)};
}
std::vector<int> adx_signals(const std::vector<double>& plus,const std::vector<double>& minus,const std::vector<double>& signal,double threshold){
  if(plus.size()!=minus.size()||plus.size()!=signal.size())throw std::invalid_argument("ADX arrays must have equal lengths");
  std::vector<int> out(plus.size(),0);for(std::size_t i=0;i<out.size();++i)if(signal[i]>threshold)out[i]=plus[i]>minus[i]?1:plus[i]<minus[i]?-1:0;return out;
}

PsarResult parabolic_sar(const std::vector<double>& high,const std::vector<double>& low,const std::vector<double>& close,double step,double max_step){
  if(high.size()!=low.size()||high.size()!=close.size()||close.size()<2)throw std::invalid_argument("aligned price arrays must contain at least two rows");
  const auto n=close.size();PsarResult out;out.psar.assign(n,0);out.trend.assign(n,0);out.signal.resize(n);double af=step,ep;
  if(close[1]>close[0]){out.trend[0]=1;out.psar[0]=low[0];ep=high[0];}else{out.trend[0]=-1;out.psar[0]=high[0];ep=low[0];}
  for(std::size_t i=1;i<n;++i){double prior_psar=out.psar[i-1],prior_af=af,prior_ep=ep;int prior_trend=out.trend[i-1];out.psar[i]=prior_psar+prior_af*(prior_ep-prior_psar);
    if(prior_trend==1){out.psar[i]=std::min({out.psar[i],low[i-1],i>1?low[i-2]:low[i-1]});if(low[i]<out.psar[i]){out.trend[i]=-1;out.psar[i]=prior_ep;af=step;ep=low[i];}else{out.trend[i]=prior_trend;if(high[i]>prior_ep){ep=high[i];af=std::min(prior_af+step,max_step);}else{ep=prior_ep;af=prior_af;}}}
    else{out.psar[i]=std::max({out.psar[i],high[i-1],i>1?high[i-2]:high[i-1]});if(high[i]>out.psar[i]){out.trend[i]=1;out.psar[i]=prior_ep;af=step;ep=high[i];}else{out.trend[i]=prior_trend;if(low[i]<prior_ep){ep=low[i];af=std::min(prior_af+step,max_step);}else{ep=prior_ep;af=prior_af;}}}}
  for(std::size_t i=0;i<n;++i) out.signal[i]=out.trend[i]==1?high[i]/out.psar[i]-1:low[i]/out.psar[i]-1;
  return out;
}
std::vector<int> psar_signals(const std::vector<double>& close,const std::vector<double>& psar){
  if(close.size()!=psar.size()) throw std::invalid_argument("price and PSAR arrays must have equal lengths");
  std::vector<int> out(close.size());
  for(std::size_t i=0;i<out.size();++i) out[i]=close[i]>psar[i]?1:close[i]<psar[i]?-1:0;
  return out;
}

namespace {
std::vector<double> midpoint(const std::vector<double>& high,const std::vector<double>& low,std::size_t window){
  std::vector<double> out(high.size(),std::numeric_limits<double>::quiet_NaN());
  for(std::size_t i=window-1;i<high.size();++i){double hi=-std::numeric_limits<double>::infinity(),lo=std::numeric_limits<double>::infinity();for(std::size_t j=i-window+1;j<=i;++j){hi=std::max(hi,high[j]);lo=std::min(lo,low[j]);}out[i]=(hi+lo)/2;}return out;
}
std::vector<double> shift(const std::vector<double>& values,int periods){
  std::vector<double> out(values.size(),std::numeric_limits<double>::quiet_NaN());for(std::size_t i=0;i<values.size();++i){const auto source=static_cast<long long>(i)-periods;if(source>=0&&static_cast<std::size_t>(source)<values.size())out[i]=values[static_cast<std::size_t>(source)];}return out;
}
}

IchimokuResult ichimoku(const std::vector<double>& high,const std::vector<double>& low,const std::vector<double>& close){
  if(high.size()!=low.size()||high.size()!=close.size())throw std::invalid_argument("high, low and close arrays must have equal lengths");
  auto tenkan=midpoint(high,low,9),kijun=midpoint(high,low,26),raw_b=midpoint(high,low,52);std::vector<double> raw_a(close.size());
  for(std::size_t i=0;i<close.size();++i)raw_a[i]=(tenkan[i]+kijun[i])/2;
  auto span_a=shift(raw_a,26),span_b=shift(raw_b,26),chikou=shift(close,-26),lagged_close=shift(close,26);
  std::vector<double> s1(close.size(),0),s2(close.size()),s3(close.size()),score(close.size());
  for(std::size_t i=0;i<close.size();++i){s2[i]=tenkan[i]/kijun[i]-1;s3[i]=chikou[i]/lagged_close[i]-1;if(close[i]>span_a[i])s1[i]=close[i]/span_a[i]-1;if(close[i]<span_b[i])s1[i]=close[i]/span_b[i]-1;score[i]=s1[i]+s2[i]+s3[i];}
  return {std::move(tenkan),std::move(kijun),std::move(span_a),std::move(span_b),std::move(chikou),std::move(s1),std::move(s2),std::move(s3),std::move(score)};
}
std::vector<int> ichimoku_signals(const std::vector<double>& close,const std::vector<double>& span_a,const std::vector<double>& span_b){
  if(close.size()!=span_a.size()||close.size()!=span_b.size())throw std::invalid_argument("close and Ichimoku arrays must have equal lengths");
  std::vector<int> out(close.size(),0);for(std::size_t i=0;i<out.size();++i){if(close[i]>span_a[i]&&close[i]>span_b[i])out[i]=1;else if(close[i]<span_a[i]&&close[i]<span_b[i])out[i]=-1;}return out;
}

CarryResult carry_signal(const std::vector<double>& cdi,const std::vector<double>& volatility){
  if(cdi.size()!=volatility.size())throw std::invalid_argument("carry arrays must have equal lengths");
  CarryResult out;out.indicator.resize(cdi.size());out.signal.resize(cdi.size());for(std::size_t i=0;i<cdi.size();++i){out.indicator[i]=cdi[i]/volatility[i];out.signal[i]=out.indicator[i]/4;}return out;
}
TrendStrengthResult trend_strength(const std::vector<std::vector<double>>& close_prices,
                                   const std::vector<std::string>& columns,
                                   std::size_t window){
  if(window==0)throw std::invalid_argument("window must be positive");
  for(const auto& row:close_prices)if(row.size()!=columns.size())throw std::invalid_argument("close prices must be rectangular and align with columns");
  TrendStrengthResult out;out.columns.reserve(columns.size());for(const auto& column:columns)out.columns.push_back(column+".trend_strength");
  out.values.assign(close_prices.size(),std::vector<double>(columns.size(),std::numeric_limits<double>::quiet_NaN()));
  for(std::size_t row=0;row<close_prices.size();++row)for(std::size_t col=0;col<columns.size();++col){
    double sign_sum=0;std::size_t count=0;const std::size_t max_lag=std::min(window,row);
    for(std::size_t lag=1;lag<=max_lag;++lag){const double current=close_prices[row][col],previous=close_prices[row-lag][col];if(std::isnan(current)||std::isnan(previous))continue;const double difference=current-previous;if(std::isnan(difference))continue;sign_sum+=(difference>0)-(difference<0);++count;}
    if(count)out.values[row][col]=sign_sum/static_cast<double>(count);
  }
  return out;
}
std::vector<double> moving_mode(const std::vector<double>& values,std::size_t window){
  if(window==0)throw std::invalid_argument("window must be positive");
  std::vector<double> out(values.size(),std::numeric_limits<double>::quiet_NaN());
  for(std::size_t i=window-1;i<values.size();++i){std::vector<double> sample(values.begin()+static_cast<std::ptrdiff_t>(i-window+1),values.begin()+static_cast<std::ptrdiff_t>(i+1));if(std::any_of(sample.begin(),sample.end(),[](double x){return std::isnan(x);}))continue;std::sort(sample.begin(),sample.end());double best=sample.front();std::size_t best_count=0;for(std::size_t j=0;j<sample.size();){std::size_t next=j+1;while(next<sample.size()&&sample[next]==sample[j])++next;const auto count=next-j;if(count>best_count){best_count=count;best=sample[j];}j=next;}out[i]=best;}
  return out;
}

std::vector<double> ewma_correlation(const std::vector<double>& close1,const std::vector<double>& close2,int span){
  if(close1.size()!=close2.size()||span<1) throw std::invalid_argument("aligned close arrays and positive span are required");
  auto vol1=indicators::ewma_volatility(close1,span),vol2=indicators::ewma_volatility(close2,span);
  const double alpha=2.0/(span+1.0),decay=1-alpha;
  std::vector<double> covariance(close1.size(),0),correlation(close1.size());
  for(std::size_t i=1;i<close1.size();++i){
    const double r1=std::log(close1[i]/close1[i-1]),r2=std::log(close2[i]/close2[i-1]);
    covariance[i]=decay*covariance[i-1]+alpha*r1*r2;
  }
  for(std::size_t i=0;i<correlation.size();++i){
    const double value=covariance[i]/(vol1[i]*vol2[i]);correlation[i]=std::isnan(value)?0:value;
  }
  return correlation;
}

std::vector<std::vector<std::vector<double>>> ewma_covariance_sequence(const std::vector<std::vector<double>>& returns,double lambda){
  const std::size_t assets=returns.empty()?0:returns.front().size();
  for(const auto& row:returns)if(row.size()!=assets)throw std::invalid_argument("returns must be rectangular");
  std::vector<std::vector<double>> covariance(assets,std::vector<double>(assets,0));
  std::vector<std::vector<std::vector<double>>> states;states.reserve(returns.size());
  for(const auto& values:returns){
    std::vector<double> row=values;for(auto& value:row)if(std::isnan(value))value=0;
    for(std::size_t i=0;i<assets;++i)for(std::size_t j=0;j<assets;++j)covariance[i][j]=lambda*covariance[i][j]+(1-lambda)*row[i]*row[j];
    states.push_back(covariance);
  }
  return states;
}

std::vector<std::vector<double>> covariance_to_correlation(const std::vector<std::vector<double>>& covariance){
  const std::size_t n=covariance.size();for(const auto& row:covariance)if(row.size()!=n)throw std::invalid_argument("covariance must be square");
  std::vector<double> deviation(n);for(std::size_t i=0;i<n;++i)deviation[i]=std::sqrt(covariance[i][i]);
  std::vector<std::vector<double>> correlation(n,std::vector<double>(n));
  for(std::size_t i=0;i<n;++i)for(std::size_t j=0;j<n;++j)correlation[i][j]=covariance[i][j]/(deviation[i]*deviation[j]);
  for(std::size_t i=0;i<n;++i)correlation[i][i]=1;
  return correlation;
}

namespace {
double ewma_covariance(const std::vector<std::vector<double>>& values,std::size_t left,std::size_t right,std::size_t span){
  const double alpha=2.0/(static_cast<double>(span)+1.0),decay=1-alpha,new_weight=alpha;
  double sum_weight=1,sum_squared_weight=1,old_weight=1,covariance=0;
  double mean_left=values.front()[left],mean_right=values.front()[right];
  if(std::isnan(mean_left)||std::isnan(mean_right))mean_left=mean_right=std::numeric_limits<double>::quiet_NaN();
  for(std::size_t row=1;row<values.size();++row){
    const double x=values[row][left],y=values[row][right];
    const bool observed=!std::isnan(x)&&!std::isnan(y);
    if(!std::isnan(mean_left)){
      sum_weight*=decay;sum_squared_weight*=decay*decay;old_weight*=decay;
      if(observed){
        const double old_mean_left=mean_left,old_mean_right=mean_right;
        if(mean_left!=x)mean_left=(old_weight*old_mean_left+new_weight*x)/(old_weight+new_weight);
        if(mean_right!=y)mean_right=(old_weight*old_mean_right+new_weight*y)/(old_weight+new_weight);
        covariance=(old_weight*(covariance+(old_mean_left-mean_left)*(old_mean_right-mean_right))+
                    new_weight*(x-mean_left)*(y-mean_right))/(old_weight+new_weight);
        sum_weight+=new_weight;sum_squared_weight+=new_weight*new_weight;old_weight+=new_weight;
        sum_weight/=old_weight;sum_squared_weight/=(old_weight*old_weight);old_weight=1;
      }
    }else if(observed){mean_left=x;mean_right=y;}
  }
  const double numerator=sum_weight*sum_weight,denominator=numerator-sum_squared_weight;
  return denominator>0?(numerator/denominator)*covariance:std::numeric_limits<double>::quiet_NaN();
}
}

std::vector<std::vector<double>> ewma_variance_covariance(
    const std::vector<std::vector<double>>& observations,std::size_t span){
  if(observations.empty()||span==0)throw std::invalid_argument("non-empty observations and positive span are required");
  const auto columns=observations.front().size();
  if(columns==0)throw std::invalid_argument("at least one column is required");
  for(const auto& row:observations)if(row.size()!=columns)throw std::invalid_argument("observations must be rectangular");
  std::vector<std::vector<double>> result(columns,std::vector<double>(columns));
  for(std::size_t i=0;i<columns;++i)for(std::size_t j=i;j<columns;++j){
    const double value=ewma_covariance(observations,i,j,span);result[i][j]=value;result[j][i]=value;
  }
  return result;
}

}  // namespace tradeswift::technical_indicators
