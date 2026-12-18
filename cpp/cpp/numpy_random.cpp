#include "numpy_random.hpp"
#include "numpy_exponential_tables.hpp"

#include <cmath>
#include <limits>

namespace tradeswift {
namespace {

constexpr std::uint32_t kInitA = 0x43b0d7e5U;
constexpr std::uint32_t kMultA = 0x931e8875U;
constexpr std::uint32_t kInitB = 0x8b51f9ddU;
constexpr std::uint32_t kMultB = 0x58f38dedU;
constexpr std::uint32_t kMixL = 0xca01f9ddU;
constexpr std::uint32_t kMixR = 0x4973f715U;
constexpr double kR = 3.6541528853610088;
constexpr double kArea = 0.004928673233974658;
constexpr double kScale = 4503599627370496.0;

std::uint32_t hash_word(std::uint32_t value, std::uint32_t& multiplier) {
  value ^= multiplier;
  multiplier *= kMultA;
  value *= multiplier;
  return value ^ (value >> 16);
}

std::array<std::uint64_t, 4> seed_words(std::uint64_t seed) {
  std::array<std::uint32_t, 4> pool{};
  std::uint32_t multiplier = kInitA;
  for (std::size_t i = 0; i < pool.size(); ++i) {
    std::uint32_t word = i == 0 ? static_cast<std::uint32_t>(seed) :
                         i == 1 ? static_cast<std::uint32_t>(seed >> 32) : 0;
    pool[i] = hash_word(word, multiplier);
  }
  for (std::size_t source = 0; source < pool.size(); ++source) {
    for (std::size_t destination = 0; destination < pool.size(); ++destination) {
      if (source != destination) {
        std::uint32_t value = kMixL * pool[destination] -
                              kMixR * hash_word(pool[source], multiplier);
        pool[destination] = value ^ (value >> 16);
      }
    }
  }
  std::array<std::uint32_t, 8> words{};
  multiplier = kInitB;
  for (std::size_t i = 0; i < words.size(); ++i) {
    std::uint32_t value = pool[i % pool.size()] ^ multiplier;
    multiplier *= kMultB;
    value *= multiplier;
    words[i] = value ^ (value >> 16);
  }
  std::array<std::uint64_t, 4> result{};
  for (std::size_t i = 0; i < result.size(); ++i)
    result[i] = static_cast<std::uint64_t>(words[i * 2]) |
                (static_cast<std::uint64_t>(words[i * 2 + 1]) << 32);
  return result;
}

struct NormalTables {
  std::array<double, 256> widths{};
  std::array<double, 256> densities{};
  std::array<std::uint64_t, 256> thresholds{};

  NormalTables() {
    const double tail_density = std::exp(-0.5 * kR * kR);
    const double tail_width = kArea / tail_density;
    widths[0] = tail_width / kScale;
    densities[0] = 1.0;
    thresholds[0] = static_cast<std::uint64_t>(kR / tail_width * kScale);
    widths[255] = kR / kScale;
    densities[255] = tail_density;
    double previous = kR;
    for (int i = 254; i >= 1; --i) {
      const double boundary = std::sqrt(-2.0 * std::log(
          kArea / previous + std::exp(-0.5 * previous * previous)));
      thresholds[i + 1] = static_cast<std::uint64_t>(boundary / previous * kScale);
      widths[i] = boundary / kScale;
      densities[i] = std::exp(-0.5 * boundary * boundary);
      previous = boundary;
    }
  }
};

}  // namespace

NumpyRandom::NumpyRandom(std::uint64_t seed) {
  const auto words = seed_words(seed);
  const uint128 initial = (static_cast<uint128>(words[0]) << 64) | words[1];
  const uint128 sequence = (static_cast<uint128>(words[2]) << 64) | words[3];
  increment_ = (sequence << 1) | 1;
  advance();
  state_ += initial;
  advance();
}

void NumpyRandom::advance() {
  constexpr uint128 multiplier =
      (static_cast<uint128>(2549297995355413924ULL) << 64) |
      4865540595714422341ULL;
  state_ = state_ * multiplier + increment_;
}

std::uint64_t NumpyRandom::next_uint64() {
  advance();
  const auto high = static_cast<std::uint64_t>(state_ >> 64);
  const auto value = high ^ static_cast<std::uint64_t>(state_);
  const unsigned rotation = static_cast<unsigned>(high >> 58);
  return (value >> rotation) | (value << ((64 - rotation) & 63));
}

double NumpyRandom::uniform() {
  return static_cast<double>(next_uint64() >> 11) * 0x1.0p-53;
}

double NumpyRandom::standard_exponential() {
  for (;;) {
    std::uint64_t bits = next_uint64() >> 3;
    const auto index = static_cast<std::size_t>(bits & 0xffU);
    bits >>= 8;
    const double value = static_cast<double>(bits) * kWe_Double[index];
    if (bits < kKe_Double[index]) return value;
    if (index == 0) return kZigguratExpR - std::log1p(-uniform());
    if ((kFe_Double[index - 1] - kFe_Double[index]) * uniform() +
            kFe_Double[index] < std::exp(-value))
      return value;
  }
}

double NumpyRandom::normal() {
  static const NormalTables table;
  for (;;) {
    const std::uint64_t bits = next_uint64();
    const unsigned index = bits & 255U;
    const auto magnitude = (bits >> 9) & 0x000fffffffffffffULL;
    double value = static_cast<double>(magnitude) * table.widths[index];
    if ((bits >> 8) & 1U) value = -value;
    if (magnitude < table.thresholds[index]) return value;
    if (index == 0) {
      for (;;) {
        const double x = -std::log1p(-uniform()) / kR;
        const double y = -std::log1p(-uniform());
        if (2 * y > x * x)
          return ((magnitude >> 8) & 1U) ? -(kR + x) : kR + x;
      }
    }
    if ((table.densities[index - 1] - table.densities[index]) * uniform() +
            table.densities[index] < std::exp(-0.5 * value * value))
      return value;
  }
}

}  // namespace tradeswift
