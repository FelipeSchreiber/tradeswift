#include "legacy_numpy_random.hpp"
#include <cmath>

namespace tradeswift {
LegacyNumpyRandom::LegacyNumpyRandom(std::uint32_t seed){
  state_[0]=seed;for(std::size_t i=1;i<state_.size();++i)state_[i]=1812433253U*(state_[i-1]^(state_[i-1]>>30))+static_cast<std::uint32_t>(i);
}
std::uint32_t LegacyNumpyRandom::next_uint32(){
  if(index_>=state_.size()){
    for(std::size_t i=0;i<state_.size();++i){const auto y=(state_[i]&0x80000000U)|(state_[(i+1)%624]&0x7fffffffU);state_[i]=state_[(i+397)%624]^(y>>1)^((y&1U)?0x9908b0dfU:0U);}
    index_=0;
  }
  auto y=state_[index_++];y^=y>>11;y^=(y<<7)&0x9d2c5680U;y^=(y<<15)&0xefc60000U;y^=y>>18;return y;
}
double LegacyNumpyRandom::uniform(){const auto a=next_uint32()>>5;const auto b=next_uint32()>>6;return (a*67108864.0+b)/9007199254740992.0;}
double LegacyNumpyRandom::normal(){
  if(has_gaussian_){has_gaussian_=false;return gaussian_;}
  double x1,x2,r2;do{x1=2*uniform()-1;x2=2*uniform()-1;r2=x1*x1+x2*x2;}while(r2>=1||r2==0);
  const double factor=std::sqrt(-2*std::log(r2)/r2);gaussian_=factor*x1;has_gaussian_=true;return factor*x2;
}
}
