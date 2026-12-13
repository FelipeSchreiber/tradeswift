#include "../cpp/technical_indicators.hpp"

#include <cassert>
#include <cmath>
#include <iostream>

int main() {
  using namespace tradeswift::technical_indicators;
  const auto values=rsi({10,9,8,7,6,7,8,9,10,9,8,7,8,9,10},3);
  const double expected[]={NAN,NAN,0,0,0,100.0/3,200.0/3,100,100,200.0/3,100.0/3,0,100.0/3,200.0/3,100};
  assert(values.size()==std::size(expected));
  for(std::size_t i=0;i<values.size();++i)if(std::isnan(expected[i]))assert(std::isnan(values[i]));else assert(std::abs(values[i]-expected[i])<1e-12);
  assert((rsi_signals(values)==std::vector<int>{0,0,0,0,0,0,0,-1,0,0,0,1,0,0,-1}));
  const auto flat=rsi({1,1,1,1,1},3);
  assert(std::isnan(flat[0])&&std::isnan(flat[1])&&std::isnan(flat[2])&&std::isnan(flat[4]));
  const std::vector<double> close={10,9,8,7,6,7,8,9,10,9};
  const auto bands=bollinger(close,3,2);
  assert(std::isnan(bands.middle[0]));assert(std::abs(bands.middle[2]-9)<1e-12);
  assert(std::abs(bands.rolling_std[2]-1)<1e-12&&std::abs(bands.upper[2]-11)<1e-12&&std::abs(bands.lower[2]-7)<1e-12);
  assert(std::abs(bands.bb_signal[2]+.5)<1e-12);
  const auto half=bollinger(close,3,.5);
  assert((bollinger_signals(close,half.upper,half.lower)==std::vector<int>{0,0,1,1,1,-1,-1,-1,-1,1}));
  const auto averages=moving_average(close,2,3);
  assert(std::abs(averages.fast[1]-9.5)<1e-12&&std::abs(averages.slow[2]-9)<1e-12&&std::abs(averages.difference[2]+.5)<1e-12);
  assert((moving_average_signals(close.size())==std::vector<int>(close.size(),0)));
  const std::vector<double> macd_close={10,9,8,7,6,7,8,9,10,9,8,7,8,9,10};
  const auto macd_result=macd(macd_close,3,5,2);
  assert(std::abs(macd_result.fast_ema[4]-6.9375)<1e-12);
  assert(std::abs(macd_result.signal_line[4]+.5941358024691368)<1e-12);
  assert(std::abs(macd_result.histogram[5]-.05319787379972574)<1e-12);
  assert((macd_signals(macd_result.histogram)==std::vector<int>{0,-1,0,0,0,1,0,0,0,-1,0,0,1,0,0}));
  std::vector<double> high,low;for(double value:macd_close){high.push_back(value+1);low.push_back(value-1);}
  const auto stochastic_result=stochastic(high,low,macd_close,3,2);
  assert(std::abs(stochastic_result.percent_k[2]-25)<1e-12);
  assert(std::abs(stochastic_result.percent_d[5]-45.83333333333333)<1e-12);
  assert(std::abs(stochastic_result.stochastic_signal[5]-33.33333333333334)<1e-12);
  assert((stochastic_signals(stochastic_result.percent_k,stochastic_result.percent_d)==std::vector<int>{0,0,0,0,0,1,0,0,0,-1,0,0,1,0,0}));
  const auto cci_result=cci(high,low,macd_close,3);
  assert(std::abs(cci_result.cci[2]+100)<1e-10&&std::abs(cci_result.cci[5]-50)<1e-10);
  assert((cci_signals(cci_result.cci)==std::vector<int>{0,0,0,0,0,1,0,0,0,-1,0,0,1,0,0}));
  std::cout<<"Technical indicator reference tests passed\n";
}
