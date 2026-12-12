#include "black_scholes.hpp"

#include <algorithm>
#include <cmath>
#include <limits>

namespace tradeswift::black_scholes {
namespace {

constexpr double kSqrtTwo = 1.4142135623730950488;
constexpr double kInvSqrtTwoPi = 0.39894228040143267794;

double cdf(double x) { return 0.5 * std::erfc(-x / kSqrtTwo); }
double pdf(double x) { return kInvSqrtTwoPi * std::exp(-0.5 * x * x); }

struct Terms {
  double f;
  double d1;
  double d2;
  double sqrt_time;
  double vol;
};

Terms terms(double spot, double strike, double time, double domestic_rate,
            double foreign_rate, double volatility, bool clamp_vol) {
  const double f = forward(spot, domestic_rate, foreign_rate, time);
  const double sqrt_time = std::sqrt(std::max(time, 1e-12));
  const double vol = clamp_vol ? std::max(volatility, 1e-8) : volatility;
  const double d1 = (std::log(f / strike) + 0.5 * vol * vol * time) / (vol * sqrt_time);
  return {f, d1, d1 - vol * sqrt_time, sqrt_time, vol};
}

}  // namespace

double forward(double spot, double domestic_rate, double foreign_rate, double time) {
  return spot * std::exp((domestic_rate - foreign_rate) * time);
}

double gk_price(double spot, double strike, double time, double domestic_rate,
                double foreign_rate, double volatility, std::string_view option) {
  const auto t = terms(spot, strike, time, domestic_rate, foreign_rate, volatility, true);
  const double discount = std::exp(-domestic_rate * time);
  return option == "call"
             ? discount * (t.f * cdf(t.d1) - strike * cdf(t.d2))
             : discount * (strike * cdf(-t.d2) - t.f * cdf(-t.d1));
}

double gk_delta(double spot, double strike, double time, double domestic_rate,
                double foreign_rate, double volatility, std::string_view option) {
  const auto t = terms(spot, strike, time, domestic_rate, foreign_rate, volatility, false);
  const double discount = std::exp(-foreign_rate * time);
  return option == "call" ? discount * cdf(t.d1) : -discount * cdf(-t.d1);
}

double gk_vega(double spot, double strike, double time, double domestic_rate,
               double foreign_rate, double volatility) {
  const auto t = terms(spot, strike, time, domestic_rate, foreign_rate, volatility, false);
  return spot * std::exp(-foreign_rate * time) * pdf(t.d1) * t.sqrt_time;
}

double gk_gamma(double spot, double strike, double time, double domestic_rate,
                double foreign_rate, double volatility) {
  const auto t = terms(spot, strike, time, domestic_rate, foreign_rate, volatility, true);
  return std::exp(-foreign_rate * time) * pdf(t.d1) / (spot * t.vol * t.sqrt_time);
}

double gk_theta(double spot, double strike, double time, double domestic_rate,
                double foreign_rate, double volatility, std::string_view option) {
  const auto t = terms(spot, strike, time, domestic_rate, foreign_rate, volatility, true);
  const double foreign_discount = std::exp(-foreign_rate * time);
  const double domestic_discount = std::exp(-domestic_rate * time);
  const double common = -spot * foreign_discount * pdf(t.d1) * t.vol / (2 * t.sqrt_time);
  return option == "call"
             ? common + foreign_rate * spot * foreign_discount * cdf(t.d1) -
                   domestic_rate * strike * domestic_discount * cdf(t.d2)
             : common - foreign_rate * spot * foreign_discount * cdf(-t.d1) +
                   domestic_rate * strike * domestic_discount * cdf(-t.d2);
}

double gk_rho(double spot, double strike, double time, double domestic_rate,
              double foreign_rate, double volatility, std::string_view option) {
  const auto t = terms(spot, strike, time, domestic_rate, foreign_rate, volatility, true);
  const double factor = strike * time * std::exp(-domestic_rate * time);
  return option == "call" ? factor * cdf(t.d2) : -factor * cdf(-t.d2);
}

double implied_vol(double price, double spot, double strike, double time, double domestic_rate,
                   double foreign_rate, std::string_view option) {
  const double nan = std::numeric_limits<double>::quiet_NaN();
  const double intrinsic = gk_price(spot, strike, time, domestic_rate, foreign_rate, 1e-6, option);
  if (price <= intrinsic + 1e-12) {
    return nan;
  }
  double low = 1e-4;
  double high = 5.0;
  double f_low = gk_price(spot, strike, time, domestic_rate, foreign_rate, low, option) - price;
  const double f_high = gk_price(spot, strike, time, domestic_rate, foreign_rate, high, option) - price;
  if (!std::isfinite(f_low) || !std::isfinite(f_high) ||
      (f_low != 0 && f_high != 0 && std::signbit(f_low) == std::signbit(f_high))) {
    return nan;
  }
  if (f_low == 0) return low;
  if (f_high == 0) return high;
  for (int i = 0; i < 200; ++i) {
    const double midpoint = (low + high) / 2.0;
    const double f_mid = gk_price(spot, strike, time, domestic_rate, foreign_rate, midpoint, option) - price;
    if (!std::isfinite(f_mid)) return nan;
    if (f_mid == 0 || high - low <= 1e-8) return midpoint;
    if (std::signbit(f_mid) == std::signbit(f_low)) {
      low = midpoint;
      f_low = f_mid;
    } else {
      high = midpoint;
    }
  }
  return nan;
}

}  // namespace tradeswift::black_scholes
