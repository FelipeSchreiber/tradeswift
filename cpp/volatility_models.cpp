#include "volatility_models.hpp"

#include <algorithm>
#include <cmath>

namespace tradeswift::volatility_models {

double market_volatility(double k, double time) {
  const double atm = .105 + .035 * std::sqrt(time);
  const double skew = .10 + .22 * std::exp(-1.5 * time);
  const double curvature = .20 + .90 * std::exp(-2 * time);
  return atm + skew * k + curvature * k * k;
}

double svi_total_variance(double k, const SviParams& p) {
  const double d = k - p.m;
  return p.a + p.b * (p.rho * d + std::sqrt(d * d + p.sigma * p.sigma));
}

double svi_implied_vol(double k, double time, const SviParams& p) {
  return std::sqrt(std::max(svi_total_variance(k, p), 1e-10) / time);
}

double sabr_vol(double forward, double strike, double time, const SabrParams& p) {
  const double one_minus_beta = 1 - p.beta;
  const double fk_beta = std::pow(forward * strike, one_minus_beta / 2);
  const double log_fk = std::log(forward / strike);
  const double z = (p.nu / p.alpha) * fk_beta * log_fk;
  const double root = std::sqrt(1 - 2 * p.rho * z + z * z);
  const double xz = std::log((root + z - p.rho) / (1 - p.rho));
  const double z_over_x = std::abs(z) < 1e-7 ? 1 : z / (xz == 0 ? 1e-12 : xz);
  const double log_squared = log_fk * log_fk;
  const double beta_squared = one_minus_beta * one_minus_beta;
  const double a = p.alpha / (fk_beta * (1 + beta_squared * log_squared / 24 +
      beta_squared * beta_squared * log_squared * log_squared / 1920));
  const double b = 1 + (beta_squared * p.alpha * p.alpha / (24 * fk_beta * fk_beta) +
      p.rho * p.beta * p.nu * p.alpha / (4 * fk_beta) +
      (2 - 3 * p.rho * p.rho) * p.nu * p.nu / 24) * time;
  return a * z_over_x * b;
}

}  // namespace tradeswift::volatility_models
