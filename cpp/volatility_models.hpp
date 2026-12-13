#pragma once

namespace tradeswift::volatility_models {

struct SviParams {
  double a, b, rho, m, sigma;
};

struct SabrParams {
  double alpha, beta, rho, nu;
};

double market_volatility(double k, double time);
double svi_total_variance(double k, const SviParams& params);
double svi_implied_vol(double k, double time, const SviParams& params);
double sabr_vol(double forward, double strike, double time, const SabrParams& params);

}  // namespace tradeswift::volatility_models
