#pragma once

#include <string_view>

namespace tradeswift::black_scholes {

double forward(double spot, double domestic_rate, double foreign_rate, double time);
double gk_price(double spot, double strike, double time, double domestic_rate,
                double foreign_rate, double volatility, std::string_view option = "call");
double gk_delta(double spot, double strike, double time, double domestic_rate,
                double foreign_rate, double volatility, std::string_view option = "call");
double gk_vega(double spot, double strike, double time, double domestic_rate,
               double foreign_rate, double volatility);
double gk_gamma(double spot, double strike, double time, double domestic_rate,
                double foreign_rate, double volatility);
double gk_theta(double spot, double strike, double time, double domestic_rate,
                double foreign_rate, double volatility, std::string_view option = "call");
double gk_rho(double spot, double strike, double time, double domestic_rate,
              double foreign_rate, double volatility, std::string_view option = "call");
double implied_vol(double price, double spot, double strike, double time, double domestic_rate,
                   double foreign_rate, std::string_view option = "call");

}  // namespace tradeswift::black_scholes
