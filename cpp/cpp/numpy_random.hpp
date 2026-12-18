#pragma once

#include <array>
#include <cstdint>

namespace tradeswift {

class NumpyRandom {
 public:
  explicit NumpyRandom(std::uint64_t seed);
  std::uint64_t next_uint64();
  double uniform();
  double standard_exponential();
  double normal();

 private:
  using uint128 = __uint128_t;
  uint128 state_ = 0;
  uint128 increment_ = 0;
  void advance();
};

}  // namespace tradeswift
