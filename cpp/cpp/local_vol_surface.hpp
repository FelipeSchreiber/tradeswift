#pragma once

#include <functional>
#include <cstdint>
#include <optional>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift {

class LocalVolSurface {
 public:
  struct Slice {
    double time;
    std::function<double(double)> variance;
  };
  struct Decomposition {
    double k, time, w, implied_vol, dwdk, d2wdk2, dwdt, term_skew, term_quartic;
    double term_curvature, denominator, local_variance, local_vol;
  };
  struct PathSummary {
    std::vector<double> times, terminal_x, terminal_density;
    std::vector<std::vector<double>> paths;
    double mean, standard_deviation, forward;
  };
  struct PriceEstimate { double price, standard_error; };

  LocalVolSurface(std::vector<Slice> slices, double spot, double domestic_rate, double foreign_rate);
  double total_variance(double k, double time) const;
  double implied_vol(double k, double time) const;
  Decomposition decompose(double k, double time) const;
  double local_vol(double k, double time) const;
  double local_vol_from_spot(double spot, double time) const;
  PathSummary simulate_paths(const std::string& model, double time,
      std::optional<double> sigma, std::optional<double> v0, double kappa,
      std::optional<double> theta, double xi, double rho, int paths,
      int keep, int bins, std::uint64_t seed=7) const;
  PriceEstimate least_squares_price(double strike,double time,const std::string& option,
      int paths,std::uint64_t seed=7) const;
  std::pair<double,double> monte_carlo_price(double strike, double time, const std::string& option,
                                              int paths = 40000, int steps = 60,
                                              std::uint64_t seed = 7) const;

 private:
  std::vector<Slice> slices_;
  double spot_, domestic_rate_, foreign_rate_;
};

}  // namespace tradeswift
