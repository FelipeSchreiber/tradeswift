#pragma once
#include "numpy_random.hpp"
#include <functional>
#include <vector>

namespace tradeswift {
void differential_evolution(std::size_t assets, NumpyRandom& seed_stream,
    const std::function<double(const std::vector<double>&)>& objective);
}
