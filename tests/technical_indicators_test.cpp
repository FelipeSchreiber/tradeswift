#include "../cpp/technical_indicators.hpp"

#include <cassert>
#include <cmath>
#include <iostream>
#include <limits>

int main() {
  using namespace tradeswift::technical_indicators;
  assert((create_signal_column({47,48,49,50,51,52,53,NAN},50,2)==std::vector<int>{-1,0,0,0,0,0,1,0}));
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
  const auto adx_result=adx(high,low,macd_close,3);
  assert(std::isnan(adx_result.adx[0]));assert(std::abs(adx_result.minus_di[1]-50)<1e-12);
  assert(std::abs(adx_result.adx[5]-77.77777777777779)<1e-12);
  assert(std::abs(adx_result.signal[5]+77.77777777777779)<1e-12);
  assert((adx_signals(adx_result.plus_di,adx_result.minus_di,adx_result.signal,20)==std::vector<int>{0,0,0,0,0,0,1,1,1,1,0,0,0,1,1}));
  const auto psar_result=parabolic_sar(high,low,macd_close,.02,.2);
  assert(std::abs(psar_result.psar[0]-11)<1e-12&&std::abs(psar_result.psar[3]-10.76)<1e-12);
  assert(std::abs(psar_result.psar[7]-5)<1e-12&&std::abs(psar_result.psar[14]-6.2)<1e-12);
  assert(psar_result.trend[6]==-1&&psar_result.trend[7]==1&&std::abs(psar_result.signal[7]-1)<1e-12);
  assert((psar_signals(macd_close,psar_result.psar)==std::vector<int>{-1,-1,-1,-1,-1,-1,-1,1,1,1,1,1,1,1,1}));
  std::vector<double> ichi_close(100),ichi_high(100),ichi_low(100);
  for(std::size_t i=0;i<ichi_close.size();++i){ichi_close[i]=i+1;ichi_high[i]=ichi_close[i]+1;ichi_low[i]=ichi_close[i]-1;}
  const auto ichi=ichimoku(ichi_high,ichi_low,ichi_close);
  assert(std::abs(ichi.tenkan[8]-5)<1e-12&&std::abs(ichi.kijun[25]-13.5)<1e-12);
  assert(std::abs(ichi.senkou_a[51]-17.75)<1e-12&&std::abs(ichi.senkou_b[77]-26.5)<1e-12);
  assert(std::abs(ichi.chikou[26]-53)<1e-12&&std::abs(ichi.score[26]-52.58620689655172)<1e-12);
  const auto ichi_signal=ichimoku_signals(ichi_close,ichi.senkou_a,ichi.senkou_b);
  for(std::size_t i=0;i<77;++i)assert(ichi_signal[i]==0);
  for(std::size_t i=77;i<100;++i)assert(ichi_signal[i]==1);
  const auto carry=carry_signal({.04,.02},{.02,0});
  assert(std::abs(carry.indicator[0]-2)<1e-12&&std::abs(carry.signal[0]-.5)<1e-12&&std::isinf(carry.signal[1]));
  const auto mode=moving_mode({1,2,2,3,3,2,1},3);
  assert(std::isnan(mode[0])&&std::isnan(mode[1]));
  assert((std::vector<double>(mode.begin()+2,mode.end())==std::vector<double>{2,2,3,3,1}));
  assert(moving_mode({4,2,4,2},4)[3]==2);
  const auto corr=ewma_correlation({100,101,99,103,102,105},{50,49,51,52,51,54},3);
  const double corr_expected[]={0,0,-.499445301140294,.18680734528666568,.20508805779710698,.8700078034130739};
  assert(corr.size()==std::size(corr_expected));for(std::size_t i=0;i<corr.size();++i)assert(std::abs(corr[i]-corr_expected[i])<1e-12);
  const auto covariances=ewma_covariance_sequence({{.1,.2},{-.05,.03},{.02,-.04}},.5);
  assert(std::abs(covariances[0][0][0]-.005)<1e-15&&std::abs(covariances[1][0][1]-.00425)<1e-15);
  assert(std::abs(covariances[2][0][0]-.002075)<1e-15&&std::abs(covariances[2][0][1]-.001725)<1e-15);
  const auto correlations=covariance_to_correlation(covariances[2]);
  assert(correlations[0][0]==1&&std::abs(correlations[0][1]-.4878670903589642)<1e-12);
  const double nan=std::numeric_limits<double>::quiet_NaN();
  const auto adjust_false=ewma_variance_covariance({{1,2,3},{2,1,nan},{4,5,2},{3,6,4}},2);
  const double ewm_expected[][3]={{.8791208791208796,1,-.7596153846153845},
      {1,4.241758241758243,.9903846153846159},{-.7596153846153845,.9903846153846159,1.7115384615384615}};
  for(std::size_t i=0;i<3;++i)for(std::size_t j=0;j<3;++j)assert(std::abs(adjust_false[i][j]-ewm_expected[i][j])<1e-12);
  const auto ewm_span_three=ewma_variance_covariance({{1,2,3},{2,1,nan},{4,5,2},{3,6,4}},3);
  assert(std::abs(ewm_span_three[0][0]-1.3095238095238095)<1e-12);
  assert(std::abs(ewm_span_three[0][1]-1.8333333333333333)<1e-12);
  const auto ewm_leading_missing=ewma_variance_covariance({{nan,2},{1,3},{2,nan},{4,5}},2);
  assert(std::abs(ewm_leading_missing[0][0]-2.6)<1e-12);
  assert(std::abs(ewm_leading_missing[0][1]-3)<1e-12);
  assert(std::abs(ewm_leading_missing[1][1]-2.75)<1e-12);
  assert(std::isnan(ewma_variance_covariance({{1,2},{3,4}},1)[0][0]));
  const auto trend=trend_strength({{1,5},{2,5},{1,3},{1,4},{NAN,6},{2,8}},
                                  {"close","other"},2);
  assert((trend.columns==std::vector<std::string>{"close.trend_strength","other.trend_strength"}));
  const double trend_expected[][2]={{NAN,NAN},{1,0},{-.5,-1},{-.5,0},{NAN,1},{1,1}};
  for(std::size_t row=0;row<6;++row)for(std::size_t col=0;col<2;++col)
    if(std::isnan(trend_expected[row][col]))assert(std::isnan(trend.values[row][col]));
    else assert(std::abs(trend.values[row][col]-trend_expected[row][col])<1e-12);
  std::cout<<"Technical indicator reference tests passed\n";
}
