#include "local_vol_surface.hpp"
#include "black_scholes.hpp"

#include <algorithm>
#include <cmath>
#include <stdexcept>
#include <utility>

namespace tradeswift {

LocalVolSurface::LocalVolSurface(std::vector<Slice> slices, double spot,
                                 double domestic_rate, double foreign_rate)
    : slices_(std::move(slices)), spot_(spot),
      domestic_rate_(domestic_rate), foreign_rate_(foreign_rate) {
  std::sort(slices_.begin(), slices_.end(),
            [](const Slice& a, const Slice& b) {
              return !std::isnan(a.time) && (std::isnan(b.time) || a.time < b.time);
            });
}

double LocalVolSurface::total_variance(double k, double time) const {
  if (slices_.empty()) throw std::out_of_range("At least one slice is required");
  const auto& first = slices_.front();
  const auto& last = slices_.back();
  if (time <= first.time) return first.variance(k) * (time / first.time);
  if (time >= last.time) return last.variance(k) * (time / last.time);
  auto high = std::lower_bound(slices_.begin(), slices_.end(), time,
                              [](const Slice& slice, double t) { return slice.time < t; });
  if (high == slices_.begin() || high == slices_.end())
    throw std::invalid_argument("Time is not comparable");
  const auto& low = *(high - 1);
  const double weight = (time - low.time) / (high->time - low.time);
  return (1 - weight) * low.variance(k) + weight * high->variance(k);
}

double LocalVolSurface::implied_vol(double k, double time) const {
  return std::sqrt(std::max(total_variance(k, time), 1e-10) / time);
}

LocalVolSurface::Decomposition LocalVolSurface::decompose(double k, double time) const {
  const double dk = 1e-3;
  const double dt = std::max(1e-4, time * 1e-3);
  const double w = std::max(total_variance(k, time), 1e-8);
  const double plus = total_variance(k + dk, time), minus = total_variance(k - dk, time);
  const double dwdk = (plus - minus) / (2 * dk);
  const double d2wdk2 = (plus - 2 * w + minus) / (dk * dk);
  const double tp = time + dt, tm = std::max(time - dt, 1e-6);
  const double dwdt = (total_variance(k, tp) - total_variance(k, tm)) / (tp - tm);
  const double skew = -(k / w) * dwdk;
  const double quartic = .25 * (-.25 - 1 / w + k * k / (w * w)) * dwdk * dwdk;
  const double curvature = .5 * d2wdk2;
  const double denominator = std::max(1 + skew + quartic + curvature, 1e-6);
  const double variance = std::max(std::max(dwdt, 1e-8) / denominator, 1e-8);
  return {k, time, w, std::sqrt(std::max(w, 1e-10) / time), dwdk, d2wdk2,
          dwdt, skew, quartic, curvature, denominator, variance, std::sqrt(variance)};
}

double LocalVolSurface::local_vol(double k, double time) const {
  return decompose(k, time).local_vol;
}

double LocalVolSurface::local_vol_from_spot(double spot, double time) const {
  const double effective_time = std::max(time, 1e-6);
  const double forward = black_scholes::forward(spot_, domestic_rate_, foreign_rate_, effective_time);
  return local_vol(std::log(spot / forward), effective_time);
}

}  // namespace tradeswift
