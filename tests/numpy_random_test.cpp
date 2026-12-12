#include "../cpp/numpy_random.hpp"

#include <array>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <iostream>

int main() {
  const std::array<std::uint64_t, 5> expected = {
      0xc621fbcd16d92688ULL, 0x705a5661a791ffc1ULL, 0xdbcd12c26eda1624ULL,
      0xb286b60e1600888dULL, 0x181c01b5339381ebULL};
  tradeswift::NumpyRandom raw(42);
  for (const auto value : expected) assert(raw.next_uint64() == value);
  const std::array<double, 6> normals = {
      0.30471707975443135, -1.0399841062404955, 0.7504511958064572,
      0.9405647163912139, -1.9510351886538364, -1.302179506862318};
  tradeswift::NumpyRandom normal(42);
  for (double value : normals) assert(std::abs(normal.normal() - value) < 1e-13);
  tradeswift::NumpyRandom large(4294967296ULL);
  assert(large.next_uint64() == 0xe3c5ebe285ac1625ULL);
  tradeswift::NumpyRandom rejection(42);
  for (int i = 0; i <= 5627; ++i) {
    const double value = rejection.normal();
    if (i == 194) assert(std::abs(value - -1.107045682043488) < 1e-13);
    if (i == 5627) assert(std::abs(value - -4.389114584864837) < 1e-13);
  }
  std::cout << "NumPy PCG64 reference tests passed\n";
}
