#include "black_scholes.hpp"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>
#include <vector>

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

namespace {
std::size_t array_size(const Array& input) {
  std::size_t size = 1;
  for (const auto dimension : input.shape) {
    if (dimension != 0 && size > std::numeric_limits<std::size_t>::max() / dimension)
      throw std::invalid_argument("array shape is too large");
    size *= dimension;
  }
  if (size != input.values.size()) throw std::invalid_argument("shape does not match values length");
  return size;
}

std::vector<std::size_t> broadcast_shape(const std::vector<const Array*>& inputs) {
  std::size_t rank = 0;
  for (const auto* input : inputs) {
    if (input == nullptr) throw std::invalid_argument("price inputs must not be null");
    (void)array_size(*input);
    rank = std::max(rank, input->shape.size());
  }
  std::vector<std::size_t> result(rank, 1);
  for (const auto* input : inputs) {
    const auto leading = rank - input->shape.size();
    for (std::size_t axis = 0; axis < input->shape.size(); ++axis) {
      const auto dimension = input->shape[axis];
      auto& current = result[leading + axis];
      if (current != dimension && current != 1 && dimension != 1)
        throw std::invalid_argument("price inputs cannot be broadcast");
      if (current == 1) current = dimension;
    }
  }
  return result;
}

std::vector<std::size_t> strides(const std::vector<std::size_t>& shape) {
  std::vector<std::size_t> result(shape.size());
  std::size_t stride = 1;
  for (std::size_t axis = shape.size(); axis > 0; --axis) {
    result[axis - 1] = stride;
    stride *= shape[axis - 1];
  }
  return result;
}
}  // namespace

Array gk_price(const Array& spot, const Array& strike, const Array& time,
               double domestic_rate, double foreign_rate, const Array& volatility,
               std::string_view option) {
  const std::vector<const Array*> inputs{&spot, &strike, &time, &volatility};
  const auto shape = broadcast_shape(inputs);
  std::size_t output_size = 1;
  for (const auto dimension : shape) {
    if (dimension != 0 && output_size > std::numeric_limits<std::size_t>::max() / dimension)
      throw std::invalid_argument("broadcast shape is too large");
    output_size *= dimension;
  }
  Array result{shape, std::vector<double>(output_size)};
  std::vector<std::vector<std::size_t>> input_strides;
  for (const auto* input : inputs) input_strides.push_back(strides(input->shape));
  std::vector<std::size_t> coordinates(shape.size());
  for (std::size_t flat = 0; flat < output_size; ++flat) {
    auto rest = flat;
    for (std::size_t axis = shape.size(); axis > 0; --axis) {
      const auto dim = shape[axis - 1];
      coordinates[axis - 1] = rest % dim;
      rest /= dim;
    }
    std::size_t offsets[4]{};
    for (std::size_t input_index = 0; input_index < inputs.size(); ++input_index) {
      const auto& input = *inputs[input_index];
      const auto leading = shape.size() - input.shape.size();
      for (std::size_t axis = 0; axis < input.shape.size(); ++axis) {
        const auto coordinate = input.shape[axis] == 1 ? 0 : coordinates[leading + axis];
        offsets[input_index] += coordinate * input_strides[input_index][axis];
      }
    }
    result.values[flat] = gk_price(spot.values[offsets[0]], strike.values[offsets[1]],
                                   time.values[offsets[2]], domestic_rate, foreign_rate,
                                   volatility.values[offsets[3]], option);
  }
  return result;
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
  double previous = 1e-4, current = 5.0;
  auto residual = [&](double volatility) {
    return gk_price(spot, strike, time, domestic_rate, foreign_rate, volatility, option) - price;
  };
  double f_previous = residual(previous), f_current = residual(current);
  if (!std::isfinite(f_previous) || !std::isfinite(f_current) ||
      (f_previous != 0 && f_current != 0 &&
       std::signbit(f_previous) == std::signbit(f_current))) {
    return nan;
  }
  if (f_previous == 0) return previous;
  if (f_current == 0) return current;
  double bracket = previous, f_bracket = f_previous;
  double previous_step = current - previous, step = previous_step;
  for (int i = 0; i < 200; ++i) {
    if (f_previous != 0 && f_current != 0 &&
        std::signbit(f_previous) != std::signbit(f_current)) {
      bracket = previous;
      f_bracket = f_previous;
      previous_step = step = current - previous;
    }
    if (std::abs(f_bracket) < std::abs(f_current)) {
      previous = current;
      current = bracket;
      bracket = previous;
      f_previous = f_current;
      f_current = f_bracket;
      f_bracket = f_previous;
    }
    const double tolerance = (1e-8 + 4 * std::numeric_limits<double>::epsilon() *
                                        std::abs(current)) / 2;
    const double bisect = (bracket - current) / 2;
    if (f_current == 0 || std::abs(bisect) < tolerance) return current;
    if (std::abs(previous_step) > tolerance && std::abs(f_current) < std::abs(f_previous)) {
      double interpolation;
      if (previous == bracket) {
        interpolation = -f_current * (current - previous) / (f_current - f_previous);
      } else {
        const double slope_previous = (f_previous - f_current) / (previous - current);
        const double slope_bracket = (f_bracket - f_current) / (bracket - current);
        interpolation = -f_current * (f_bracket * slope_bracket - f_previous * slope_previous) /
                        (slope_bracket * slope_previous * (f_bracket - f_previous));
      }
      if (2 * std::abs(interpolation) <
          std::min(std::abs(previous_step), 3 * std::abs(bisect) - tolerance)) {
        previous_step = step;
        step = interpolation;
      } else {
        previous_step = step = bisect;
      }
    } else previous_step = step = bisect;
    previous = current;
    f_previous = f_current;
    current += std::abs(step) > tolerance ? step : std::copysign(tolerance, bisect);
    f_current = residual(current);
    if (!std::isfinite(f_current)) return nan;
  }
  return nan;
}

}  // namespace tradeswift::black_scholes
