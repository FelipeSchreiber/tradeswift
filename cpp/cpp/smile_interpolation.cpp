#include "smile_interpolation.hpp"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace tradeswift::smile_interpolation {
namespace {

std::array<double, 3> fit_quadratic(const std::vector<double>& k,
                                    const std::vector<double>& iv,
                                    double center, double scale) {
  // Modified Gram-Schmidt on centered, scaled columns avoids normal equations.
  const std::size_t n = k.size();
  std::array<std::vector<double>, 3> q{std::vector<double>(n),
                                      std::vector<double>(n),
                                      std::vector<double>(n)};
  for (std::size_t i = 0; i < n; ++i) {
    const double x = (k[i] - center) / scale;
    q[0][i] = 1;
    q[1][i] = x;
    q[2][i] = x * x;
  }
  double r[3][3]{}, b[3]{};
  for (int j = 0; j < 3; ++j) {
    // Reorthogonalization improves the fit for unevenly spaced strikes.
    for (int pass = 0; pass < 2; ++pass) {
      for (int p = 0; p < j; ++p) {
        double dot = 0;
        for (std::size_t i = 0; i < n; ++i) dot += q[p][i] * q[j][i];
        r[p][j] += dot;
        for (std::size_t i = 0; i < n; ++i) q[j][i] -= dot * q[p][i];
      }
    }
    for (double v : q[j]) r[j][j] = std::hypot(r[j][j], v);
    if (r[j][j] <= std::numeric_limits<double>::epsilon() * n)
      throw std::invalid_argument("quadratic fit is rank deficient");
    for (double& v : q[j]) v /= r[j][j];
    for (std::size_t i = 0; i < n; ++i) b[j] += q[j][i] * iv[i];
  }
  std::array<double, 3> result{};
  for (int j = 2; j >= 0; --j) {
    for (int p = j + 1; p < 3; ++p) b[j] -= r[j][p] * result[p];
    result[j] = b[j] / r[j][j];
  }
  return result;
}

}  // namespace

Smile::Smile(const std::vector<double>& k, const std::vector<double>& iv,
             const std::string& method)
    : method_(Method::linear), k_(k), iv_(iv) {
  if (method == "linear") method_ = Method::linear;
  else if (method == "spline") method_ = Method::spline;
  else if (method == "poly") method_ = Method::poly;
  else throw std::invalid_argument("unsupported interpolation method: " + method);

  if (k.empty() || k.size() != iv.size())
    throw std::invalid_argument("k and iv must have equal nonzero length");
  for (std::size_t i = 0; i < k.size(); ++i) {
    if (!std::isfinite(k[i]) || !std::isfinite(iv[i]))
      throw std::invalid_argument("k and iv must be finite");
    if (method_ != Method::poly && i && k[i] <= k[i - 1])
      throw std::invalid_argument("k must be strictly increasing");
  }

  if (method_ == Method::poly) {
    if (k.size() < 3) throw std::invalid_argument("quadratic fit needs at least three points");
    const auto bounds = std::minmax_element(k.begin(), k.end());
    center_ = *bounds.first / 2 + *bounds.second / 2;
    scale_ = std::max(std::abs(*bounds.first - center_), std::abs(*bounds.second - center_));
    if (!(scale_ > 0) || !std::isfinite(scale_))
      throw std::invalid_argument("quadratic fit is rank deficient");
    poly_ = fit_quadratic(k, iv, center_, scale_);
  } else if (method_ == Method::spline) {
    if (k.size() < 2) throw std::invalid_argument("spline needs at least two points");
    const std::size_t n = k.size();
    second_.assign(n, 0);
    std::vector<double> diagonal(n, 0), rhs(n, 0);
    for (std::size_t i = 1; i + 1 < n; ++i) {
      const double left = k[i] - k[i - 1], right = k[i + 1] - k[i];
      diagonal[i] = 2 * (left + right);
      rhs[i] = 6 * ((iv[i + 1] - iv[i]) / right - (iv[i] - iv[i - 1]) / left);
      if (i > 1) {
        const double factor = left / diagonal[i - 1];
        diagonal[i] -= factor * left;
        rhs[i] -= factor * rhs[i - 1];
      }
    }
    for (std::size_t i = n - 2; i > 0; --i)
      second_[i] = (rhs[i] - (k[i + 1] - k[i]) * second_[i + 1]) / diagonal[i];
  }
}

double Smile::operator()(double k) const {
  if (method_ == Method::poly) {
    const double x = (k - center_) / scale_;
    return (poly_[2] * x + poly_[1]) * x + poly_[0];
  }
  if (std::isnan(k)) return k;
  if (method_ == Method::linear) {
    if (k <= k_.front()) return iv_.front();
    if (k >= k_.back()) return iv_.back();
  }
  const auto it = std::upper_bound(k_.begin(), k_.end(), k);
  const std::size_t i = it == k_.begin() ? 0
      : it == k_.end() ? k_.size() - 2 : static_cast<std::size_t>(it - k_.begin() - 1);
  const double h = k_[i + 1] - k_[i], t = (k - k_[i]) / h;
  if (method_ == Method::linear) return iv_[i] + t * (iv_[i + 1] - iv_[i]);
  return (1 - t) * iv_[i] + t * iv_[i + 1] +
      h * h / 6 * (((1 - t) * (1 - t) * (1 - t) - (1 - t)) * second_[i] +
                   (t * t * t - t) * second_[i + 1]);
}

std::optional<PolynomialParams> Smile::params() const {
  if (method_ != Method::poly) return std::nullopt;
  const double c2 = (poly_[2] / scale_) / scale_;
  const double c1 = poly_[1] / scale_ - 2 * center_ * c2;
  return PolynomialParams{c2, c1, poly_[0] - center_ * (poly_[1] / scale_) +
                                    center_ * center_ * c2};
}

}  // namespace tradeswift::smile_interpolation
