#include "differential_evolution.hpp"
#include "legacy_numpy_random.hpp"
#include "sobol_directions.hpp"
#include <algorithm>
#include <array>
#include <cmath>
#include <numeric>
#include <stdexcept>

namespace tradeswift {
namespace {
using Vector = std::vector<double>;
using Population = std::vector<Vector>;
using Objective = std::function<double(const Vector&)>;

// default_rng.integers(1_000_000_000) samples the low 32-bit word first.
std::uint32_t solver_seed(NumpyRandom& stream) {
    constexpr std::uint64_t bound = 1000000000;
    for (;;) {
        const auto bits = stream.next_uint64();
        for (int offset : {0, 32}) {
            auto product = static_cast<std::uint32_t>(bits >> offset) * bound;
            if (static_cast<std::uint32_t>(product) >= (1ULL << 32) % bound)
                return product >> 32;
        }
    }
}

std::size_t index_below(LegacyNumpyRandom& rng, std::size_t bound) {
    if (bound == 1) return 0;
    std::uint32_t mask = 1;
    while (mask < bound - 1) mask = 2 * mask + 1;
    std::uint32_t value;
    do { value = rng.next_uint32() & mask; } while (value >= bound);
    return value;
}

Population sobol(LegacyNumpyRandom& rng, std::size_t n) {
    if (n > std::size(sobol_directions)) throw std::invalid_argument("Sobol supports up to 500 assets");
    std::size_t size = 1;
    while (size < 15 * n) size *= 2;
    Population points(size, Vector(n));
    std::vector<unsigned> shifts(n);
    for (auto& shift : shifts)
        for (int i = 0; i < 30; ++i) shift |= (rng.next_uint32() & 1U) << i;

    // Consume the complete random matrix before discarding the upper triangle.
    for (std::size_t j = 0; j < n; ++j) {
        std::array<unsigned, 13> columns{};
        for (int row = 0; row < 30; ++row) {
            unsigned mask = 1U << (29 - row);
            for (int k = 0; k < 30; ++k) {
                const auto bit = rng.next_uint32() & 1U;
                if (k < row && bit) mask |= 1U << (29 - k);
            }
            for (int k = 0; k < 13; ++k)
                columns[k] |= __builtin_parity((mask >> 17) & sobol_directions[j][k]) << (29-row);
        }
        auto value = shifts[j];
        points[0][j] = value * 0x1p-30;
        for (std::size_t i = 1; i < size; ++i) {
            value ^= columns[__builtin_ctz(static_cast<unsigned>(i))];
            points[i][j] = value * 0x1p-30;
        }
    }
    return points;
}

Vector logits(Vector point) {
    for (auto& x : point) x = 8 * (x - .5);
    return point;
}

double dot(const Vector& a, const Vector& b) {
    return std::inner_product(a.begin(), a.end(), b.begin(), 0.);
}

// Box-constrained limited-memory BFGS on logits. Finite-difference evaluations
// are visible in the objective history just like every population member.
void polish(Vector x, const Objective& evaluate) {
    struct Update { Vector s, y; double rho; };
    std::vector<Update> updates;
    const auto n = x.size();
    auto gradient = [&](Vector point, double value) {
        Vector g(n);
        for (std::size_t j = 0; j < n; ++j) {
            double original = point[j];
            point[j] += original + 1e-8 <= 4 ? 1e-8 : -1e-8;
            g[j] = (evaluate(point) - value) / (point[j] - original);
            point[j] = original;
        }
        return g;
    };
    double value = evaluate(x);
    Vector g = gradient(x, value);
    for (int iteration = 0; iteration < 15000; ++iteration) {
        Vector d(n), alpha(updates.size());
        double norm = 0;
        for (std::size_t j = 0; j < n; ++j) {
            d[j] = std::clamp(x[j] - g[j], -4., 4.) - x[j];
            norm = std::max(norm, std::abs(d[j]));
        }
        if (norm <= 1e-5) return;
        for (std::size_t k = updates.size(); k-- > 0;) {
            const auto& u = updates[k];
            alpha[k] = dot(u.s, d) * u.rho;
            for (std::size_t j = 0; j < n; ++j) d[j] -= alpha[k] * u.y[j];
        }
        if (!updates.empty()) {
            const auto& u = updates.back();
            const double scale = 1 / (u.rho * dot(u.y, u.y));
            for (auto& v : d) v *= scale;
        }
        for (std::size_t k = 0; k < updates.size(); ++k) {
            const auto& u = updates[k];
            const double beta = dot(u.y, d) * u.rho;
            for (std::size_t j = 0; j < n; ++j) d[j] += (alpha[k] - beta) * u.s[j];
        }
        double step = 1;
        Vector trial(n), s(n), y(n);
        bool accepted = false;
        for (int line = 0; line < 20; ++line, step *= .5) {
            for (std::size_t j = 0; j < n; ++j) {
                trial[j] = std::clamp(x[j] + step * d[j], -4., 4.);
                s[j] = trial[j] - x[j];
            }
            const auto candidate = evaluate(trial);
            auto next = gradient(trial, candidate);
            if (candidate > value + 1e-4 * dot(g, s)) continue;
            if (value - candidate <= 2.220446049250313e-9 *
                std::max({1., std::abs(value), std::abs(candidate)})) return;
            for (std::size_t j = 0; j < n; ++j) y[j] = next[j] - g[j];
            const auto sy = dot(s, y);
            if (sy > 0) {
                if (updates.size() == 10) updates.erase(updates.begin());
                updates.push_back({s, y, 1 / sy});
            }
            x = trial; value = candidate; g = std::move(next);
            accepted = true;
            break;
        }
        if (!accepted) return;
    }
}
} // namespace

void differential_evolution(std::size_t n, NumpyRandom& seed_stream, const Objective& evaluate) {
    LegacyNumpyRandom rng(solver_seed(seed_stream));
    auto points = sobol(rng, n);
    const auto size = points.size();
    Vector energy(size);
    std::vector<std::size_t> order(size), forced(size);
    std::iota(order.begin(), order.end(), 0);
    auto promote = [&] {
        const auto best = std::min_element(energy.begin(), energy.end()) - energy.begin();
        std::swap(energy[0], energy[best]);
        std::swap(points[0], points[best]);
    };
    for (std::size_t i = 0; i < size; ++i) energy[i] = evaluate(logits(points[i]));
    promote();
    for (int generation = 0; generation < 80; ++generation) {
        const double scale = .5 + .5 * rng.uniform();
        Population trial(size, Vector(n));
        for (std::size_t i = 0; i < size; ++i) {
            for (auto k = size; k > 1; --k) std::swap(order[k-1], order[index_below(rng, k)]);
            auto a = order[0] == i ? 1 : 0;
            auto b = order[a+1] == i ? a+2 : a+1;
            for (std::size_t j = 0; j < n; ++j)
                trial[i][j] = points[0][j] + scale * (points[order[a]][j] - points[order[b]][j]);
        }
        for (auto& j : forced) j = index_below(rng, n);
        for (std::size_t i = 0; i < size; ++i)
            for (std::size_t j = 0; j < n; ++j)
                if (rng.uniform() >= .7 && j != forced[i]) trial[i][j] = points[i][j];
        for (auto& row : trial)
            for (auto& v : row) if (v < 0 || v > 1) v = rng.uniform();
        for (std::size_t i = 0; i < size; ++i) {
            const double candidate = evaluate(logits(trial[i]));
            if (candidate <= energy[i]) {
                points[i] = std::move(trial[i]);
                energy[i] = candidate;
            }
        }
        promote();
        double mean = std::accumulate(energy.begin(), energy.end(), 0.) / size;
        double ss = 0;
        for (auto v : energy) ss += (v-mean)*(v-mean);
        if (std::sqrt(ss / size) <= 1e-8 * std::abs(mean)) break;
    }
    polish(logits(points.front()), evaluate);
}
} // namespace tradeswift
