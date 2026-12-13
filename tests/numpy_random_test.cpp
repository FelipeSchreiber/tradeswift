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
  const std::array<double, 12> exponentials = {
      2.4042086039659947, 2.3361896558244535, 2.384760999874255,
      0.2797942898515832, 0.08643739969837702, 1.4526605157061507,
      1.4099606942575735, 3.1242959565494974, 0.0792941971835091,
      1.0465608465431644, 0.07043630679780821, 1.0890236280239596};
  tradeswift::NumpyRandom exponential(42);
  for (double value : exponentials) assert(std::abs(exponential.standard_exponential() - value) < 1e-14);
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
