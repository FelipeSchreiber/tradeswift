#pragma once

#include <array>
#include <optional>
#include <string>
#include <vector>

namespace tradeswift::smile_interpolation {

struct PolynomialParams {
  double c2, c1, c0;
};

class Smile {
 public:
  Smile(const std::vector<double>& k, const std::vector<double>& iv,
        const std::string& method);

  double operator()(double k) const;
  std::optional<PolynomialParams> params() const;

 private:
  enum class Method { linear, spline, poly };
  Method method_;
  std::vector<double> k_, iv_, second_;
  std::array<double, 3> poly_{};
  double center_ = 0, scale_ = 1;
};

}  // namespace tradeswift::smile_interpolation
