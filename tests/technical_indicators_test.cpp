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
  std::cout<<"RSI indicator reference tests passed\n";
}
