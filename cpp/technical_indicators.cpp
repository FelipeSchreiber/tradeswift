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

}  // namespace tradeswift::technical_indicators
