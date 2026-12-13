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

}  // namespace tradeswift::technical_indicators
