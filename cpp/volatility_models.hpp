#pragma once
#include <vector>
#include <map>
#include <string>

namespace tradeswift::volatility_models {

struct SviParams {
  double a, b, rho, m, sigma;
};

struct SabrParams {
  double alpha, beta, rho, nu;
};

struct SviFit { SviParams params; double rmse; };
struct SabrFit { SabrParams params; double rmse; };
struct SurfacePoint { std::string tenor; double time, log_moneyness, implied_volatility; };

double market_volatility(double k, double time);
double svi_total_variance(double k, const SviParams& params);
double svi_implied_vol(double k, double time, const SviParams& params);
double sabr_vol(double forward, double strike, double time, const SabrParams& params);
SviFit fit_svi_slice(const std::vector<double>& k, const std::vector<double>& iv, double time);
SabrFit fit_sabr_slice(double forward, const std::vector<double>& strikes,
                       const std::vector<double>& iv, double time, double beta = 0.5);
std::map<std::string,SviParams> fit_svi_surface(std::vector<SurfacePoint> points);

}  // namespace tradeswift::volatility_models
