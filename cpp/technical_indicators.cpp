#include "technical_indicators.hpp"

#include <cmath>
#include <limits>
#include <stdexcept>

namespace tradeswift::technical_indicators {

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

}  // namespace tradeswift::technical_indicators
