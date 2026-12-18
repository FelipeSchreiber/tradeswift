#pragma once
#include <array>
#include <cstdint>
#include <cstddef>
namespace tradeswift {
class LegacyNumpyRandom {
 public:
  explicit LegacyNumpyRandom(std::uint32_t seed);
  std::uint32_t next_uint32();
  double uniform();
  double normal();
 private:
  std::array<std::uint32_t,624> state_{};
  std::size_t index_=624;
  bool has_gaussian_=false;
  double gaussian_=0;
};
}
