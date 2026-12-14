#include "volatility_models.hpp"

#include <algorithm>
#include <cmath>
#include <functional>
#include <limits>
#include <stdexcept>

namespace tradeswift::volatility_models {

double market_volatility(double k, double time) {
  const double atm = .105 + .035 * std::sqrt(time);
  const double skew = .10 + .22 * std::exp(-1.5 * time);
  const double curvature = .20 + .90 * std::exp(-2 * time);
  return atm + skew * k + curvature * k * k;
}

double svi_total_variance(double k, const SviParams &p) {
  const double d = k - p.m;
  return p.a + p.b * (p.rho * d + std::sqrt(d * d + p.sigma * p.sigma));
}

double svi_implied_vol(double k, double time, const SviParams &p) {
  return std::sqrt(std::max(svi_total_variance(k, p), 1e-10) / time);
}

double sabr_vol(double forward, double strike, double time,
                const SabrParams &p) {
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
                                         beta_squared * beta_squared *
                                             log_squared * log_squared / 1920));
  const double b =
      1 + (beta_squared * p.alpha * p.alpha / (24 * fk_beta * fk_beta) +
           p.rho * p.beta * p.nu * p.alpha / (4 * fk_beta) +
           (2 - 3 * p.rho * p.rho) * p.nu * p.nu / 24) *
              time;
  return a * z_over_x * b;
}

namespace {
using Residual =
    std::function<std::vector<double>(const std::vector<double> &)>;
std::vector<double> solve(std::vector<std::vector<double>> a,
                          std::vector<double> b) {
  const auto n = b.size();
  for (std::size_t p = 0; p < n; ++p) {
    std::size_t q = p;
    for (std::size_t i = p + 1; i < n; ++i)
      if (std::abs(a[i][p]) > std::abs(a[q][p]))
        q = i;
    std::swap(a[p], a[q]);
    std::swap(b[p], b[q]);
    if (std::abs(a[p][p]) < 1e-20)
      a[p][p] += 1e-12;
    double d = a[p][p];
    for (std::size_t j = p; j < n; ++j)
      a[p][j] /= d;
    b[p] /= d;
    for (std::size_t i = 0; i < n; ++i)
      if (i != p) {
        double z = a[i][p];
        for (std::size_t j = p; j < n; ++j)
          a[i][j] -= z * a[p][j];
        b[i] -= z * b[p];
      }
  }
  return b;
}
using Vector = std::vector<double>;
using Matrix = std::vector<Vector>;
double dot(const Vector &a, const Vector &b) {
  double total = 0;
  for (size_t i = 0; i < a.size(); ++i)
    total += a[i] * b[i];
  return total;
}
double norm(const Vector &x) { return std::sqrt(dot(x, x)); }
Vector scale(Vector x, double s) {
  for (double &v : x)
    v *= s;
  return x;
}
Vector product(const Matrix &a, const Vector &b) {
  Vector r(b.size());
  for (size_t i = 0; i < r.size(); ++i)
    r[i] = dot(a[i], b);
  return r;
}

// Solve the small (3 or 5 variable) trust-region subproblem in scaled
// coordinates. The secular equation is ||(H + mu I)^-1 g|| = radius.
Vector trust_step(const Matrix &h, const Vector &g, double radius, double &mu,
                  bool full) {
  auto inverse = [&](double shift, const Vector &rhs) {
    Matrix a = h;
    for (size_t i = 0; i < a.size(); ++i)
      a[i][i] += shift;
    return solve(std::move(a), rhs);
  };
  auto direction = scale(g, -1);
  double low = 0, high = norm(g) / radius;
  if (full) {
    auto p = inverse(0, direction);
    double length = norm(p);
    if (length <= radius) {
      mu = 0;
      return p;
    }
    low = (length - radius) * length / dot(p, inverse(0, p));
  }
  for (int i = 0; i < 10; ++i) {
    if (!(mu > 0 && mu >= low && mu <= high))
      mu = std::max(.001 * high, std::sqrt(low * high));
    auto p = inverse(mu, direction);
    double length = norm(p);
    if (length < radius)
      high = mu;
    double correction = (length - radius) * length / dot(p, inverse(mu, p));
    low = std::max(low, mu + correction);
    mu += length / radius * correction;
    if (std::abs(length - radius) < .01 * radius)
      break;
  }
  auto p = inverse(mu, direction);
  return scale(p, radius / norm(p));
}

// If a step crosses a bound, compare a truncated step, a reflected
// direction and a scaled gradient step using the local quadratic model.
Vector feasible_step(const Matrix &h, const Vector &g, Vector p,
                     const Vector &lo, const Vector &hi, double radius,
                     double fraction) {
  const auto n = p.size();
  const Vector zero(n);
  auto distance = [&](size_t i, const Vector &start, const Vector &v) {
    if (v[i] == 0)
      return std::numeric_limits<double>::infinity();
    return ((v[i] > 0 ? hi[i] : lo[i]) - start[i]) / v[i];
  };
  auto bound = [&](const Vector &start, const Vector &v) {
    double t = std::numeric_limits<double>::infinity();
    for (size_t i = 0; i < n; ++i)
      t = std::min(t, distance(i, start, v));
    return t;
  };
  double crossing = bound(zero, p);
  if (crossing >= 1)
    return p;
  auto reflected = p;
  for (size_t i = 0; i < n; ++i)
    if (distance(i, zero, p) == crossing)
      reflected[i] *= -1;
  auto edge = scale(p, crossing);
  auto best = scale(edge, fraction);
  auto model = [&](const Vector &step) {
    return dot(g, step) + .5 * dot(step, product(h, step));
  };
  auto consider = [&](Vector start, const Vector &v, double begin, double end) {
    if (begin > end)
      return;
    auto hv = product(h, v);
    double t =
        std::clamp(-(dot(g, v) + dot(start, hv)) / dot(v, hv), begin, end);
    for (size_t i = 0; i < n; ++i)
      start[i] += t * v[i];
    if (model(start) < model(best))
      best = std::move(start);
  };
  double a = dot(reflected, reflected), b = dot(edge, reflected);
  double circle = (std::sqrt(std::max(
                       0., b * b + a * (radius * radius - dot(edge, edge)))) -
                   b) /
                  a;
  double wall = bound(edge, reflected), room = std::min(circle, wall);
  if (room > 0)
    consider(edge, reflected, (1 - fraction) * crossing / room,
             wall <= circle ? fraction * wall : circle);
  auto descent = scale(g, -1);
  double limit = bound(zero, descent), length = radius / norm(g);
  consider(zero, descent, 0, limit < length ? fraction * limit : length);
  return best;
}

Vector bounded_least_squares(const Residual &residual, Vector x,
                             const Vector &lower, const Vector &upper) {
  const auto n = x.size();
  for (size_t i = 0; i < n; ++i) {
    if (x[i] < lower[i] || x[i] > upper[i])
      throw std::invalid_argument("initial fit parameters outside bounds");
    x[i] = std::clamp(x[i], lower[i] + 1e-10 * std::max(1., std::abs(lower[i])),
                      upper[i] - 1e-10 * std::max(1., std::abs(upper[i])));
  }
  auto f = residual(x);
  double cost = .5 * dot(f, f), radius = 0, mu = 0;
  int evaluations = 1;
  while (evaluations < 5000) {
    // Coleman-Li scaling uses the distance to the bound in the descent
    // direction.
    Matrix columns(n, Vector(f.size())), h(n, Vector(n));
    Vector g(n), d(n), lo(n), hi(n);
    double optimality = 0;
    for (size_t i = 0; i < n; ++i) {
      double dx = std::sqrt(std::numeric_limits<double>::epsilon()) *
                  std::max(1., std::abs(x[i])) * (x[i] < 0 ? -1 : 1);
      if (x[i] + dx > upper[i] || x[i] + dx < lower[i])
        dx = -dx;
      Vector offset = x;
      offset[i] += dx;
      auto values = residual(offset);
      for (size_t r = 0; r < f.size(); ++r)
        columns[i][r] = (values[r] - f[r]) / (offset[i] - x[i]);
      double gradient = dot(columns[i], f);
      double v = gradient > 0   ? x[i] - lower[i]
                 : gradient < 0 ? upper[i] - x[i]
                                : 1.;
      optimality = std::max(optimality, std::abs(gradient) * v);
      d[i] = std::sqrt(v);
      g[i] = gradient * d[i];
      lo[i] = (lower[i] - x[i]) / d[i];
      hi[i] = (upper[i] - x[i]) / d[i];
      for (auto &value : columns[i])
        value *= d[i];
      for (size_t j = 0; j <= i; ++j)
        h[i][j] = h[j][i] = dot(columns[i], columns[j]);
      h[i][i] += std::abs(gradient);
    }
    if (optimality < 1e-8)
      break;
    if (evaluations == 1) {
      auto scaled = x;
      for (size_t i = 0; i < n; ++i)
        scaled[i] /= d[i];
      radius = norm(scaled);
      if (radius == 0)
        radius = 1;
    }
    while (evaluations < 5000) {
      auto step =
          feasible_step(h, g, trust_step(h, g, radius, mu, f.size() >= n), lo,
                        hi, radius, std::max(.995, 1 - optimality));
      double prediction = -dot(g, step) - .5 * dot(step, product(h, step));
      double length = norm(step);
      Vector trial = x;
      for (size_t i = 0; i < n; ++i) {
        step[i] *= d[i];
        trial[i] =
            std::clamp(x[i] + step[i], std::nextafter(lower[i], upper[i]),
                       std::nextafter(upper[i], lower[i]));
      }
      auto next = residual(trial);
      ++evaluations;
      double next_cost = .5 * dot(next, next);
      double gain = cost - next_cost,
             quality = prediction > 0 ? gain / prediction : 0;
      bool stop = (gain < 1e-8 * cost && quality > .25) ||
                  norm(step) < 1e-8 * (1e-8 + norm(x));
      double old_radius = radius;
      if (quality < .25)
        radius = .25 * length;
      else if (quality > .75 && length > .95 * radius)
        radius *= 2;
      if (radius <= 0)
        return x;
      mu *= old_radius / radius;
      if (gain > 0) {
        x = std::move(trial);
        f = std::move(next);
        cost = next_cost;
        if (stop)
          return x;
        break;
      }
      if (stop)
        return x;
    }
  }
  return x;
}
double interpolate(const std::vector<double> &x, const std::vector<double> &y,
                   double at) {
  if (at <= x.front())
    return y.front();
  if (at >= x.back())
    return y.back();
  for (std::size_t i = 1; i < x.size(); ++i)
    if (at <= x[i])
      return y[i - 1] + (y[i] - y[i - 1]) * (at - x[i - 1]) / (x[i] - x[i - 1]);
  return y.back();
}
void validate_slice(const std::vector<double> &x, const std::vector<double> &iv,
                    double time) {
  if (x.empty() || x.size() != iv.size() || !(time > 0) || !std::isfinite(time))
    throw std::invalid_argument("invalid volatility slice");
  for (std::size_t i = 0; i < x.size(); ++i)
    if (!std::isfinite(x[i]) || !std::isfinite(iv[i]))
      throw std::invalid_argument("slice values must be finite");
}
} // namespace

SviFit fit_svi_slice(const std::vector<double> &k,
                     const std::vector<double> &iv, double time) {
  validate_slice(k, iv, time);
  std::vector<double> w(k.size());
  for (std::size_t i = 0; i < k.size(); ++i)
    w[i] = iv[i] * iv[i] * time;
  std::vector<double> x0 = {std::max(interpolate(k, w, 0) * .5, 1e-4), .1, -.3,
                            0, .1};
  const Residual residual = [&](const std::vector<double> &v) {
    SviParams p{v[0], v[1], v[2], v[3], v[4]};
    std::vector<double> e(k.size());
    for (std::size_t i = 0; i < k.size(); ++i)
      e[i] = svi_total_variance(k[i], p) - w[i];
    return e;
  };
  auto x = bounded_least_squares(residual, x0, {-1, 1e-6, -.999, -1, 1e-4},
                                 {1, 5, .999, 1, 2});
  SviParams p{x[0], x[1], x[2], x[3], x[4]};
  double error = 0;
  for (std::size_t i = 0; i < k.size(); ++i) {
    double d = svi_implied_vol(k[i], time, p) - iv[i];
    error += d * d;
  }
  return {p, std::sqrt(error / k.size())};
}

SabrFit fit_sabr_slice(double forward, const std::vector<double> &strikes,
                       const std::vector<double> &iv, double time,
                       double beta) {
  validate_slice(strikes, iv, time);
  if (!(forward > 0) || !(beta >= 0 && beta <= 1))
    throw std::invalid_argument("forward and beta are invalid");
  for (double strike : strikes)
    if (!(strike > 0))
      throw std::invalid_argument("strikes must be positive");
  double atm;
  if (strikes.front() < forward && forward < strikes.back())
    atm = interpolate(strikes, iv, forward);
  else {
    auto sorted = iv;
    std::sort(sorted.begin(), sorted.end());
    atm = .5 * (sorted[(iv.size() - 1) / 2] + sorted[iv.size() / 2]);
  }
  auto x = bounded_least_squares(
      [&](const std::vector<double> &v) {
        SabrParams p{v[0], beta, v[1], v[2]};
        std::vector<double> e(iv.size());
        for (std::size_t i = 0; i < iv.size(); ++i)
          e[i] = sabr_vol(forward, strikes[i], time, p) - iv[i];
        return e;
      },
      {atm * std::pow(forward, 1 - beta), -.3, .6}, {1e-4, -.999, 1e-4},
      {5, .999, 5});
  SabrParams p{x[0], beta, x[1], x[2]};
  double error = 0;
  for (std::size_t i = 0; i < iv.size(); ++i) {
    double d = sabr_vol(forward, strikes[i], time, p) - iv[i];
    error += d * d;
  }
  return {p, std::sqrt(error / iv.size())};
}

std::map<std::string, SviParams>
fit_svi_surface(std::vector<SurfacePoint> points) {
  std::map<std::string, std::vector<SurfacePoint>> groups;
  for (auto &point : points)
    groups[point.tenor].push_back(std::move(point));
  std::map<std::string, SviParams> fitted;
  for (auto &[tenor, group] : groups) {
    std::stable_sort(group.begin(), group.end(),
                     [](const auto &a, const auto &b) {
                       return a.log_moneyness < b.log_moneyness;
                     });
    if (group.empty())
      continue;
    std::vector<double> k, iv;
    k.reserve(group.size());
    iv.reserve(group.size());
    for (const auto &point : group) {
      k.push_back(point.log_moneyness);
      iv.push_back(point.implied_volatility);
    }
    fitted[tenor] = fit_svi_slice(k, iv, group.front().time).params;
  }
  return fitted;
}

} // namespace tradeswift::volatility_models
