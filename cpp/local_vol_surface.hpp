#pragma once

#include <functional>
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

  LocalVolSurface(std::vector<Slice> slices, double spot, double domestic_rate, double foreign_rate);
  double total_variance(double k, double time) const;
  double implied_vol(double k, double time) const;
  Decomposition decompose(double k, double time) const;
  double local_vol(double k, double time) const;
  double local_vol_from_spot(double spot, double time) const;

 private:
  std::vector<Slice> slices_;
  double spot_, domestic_rate_, foreign_rate_;
};

}  // namespace tradeswift
