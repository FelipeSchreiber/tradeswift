#pragma once
#include <cstdint>
#include <filesystem>
#include <string>
#include <vector>

namespace tradeswift {
class LegacyNumpyRandom;
}
namespace tradeswift::forecast {
struct SideData {
  std::vector<std::string> dates;
  std::vector<std::vector<float>> features;
  std::vector<float> labels;
};

void validate_training_fold(const SideData &data, const std::vector<int> &rows,
                            int fold);
struct Parameters {
  double sample, rate;
  int depth;
  int classes = 2;
};

std::vector<std::vector<float>>
predict_at(const SideData &data, const std::vector<int> &train,
           const std::vector<int> &test,
           const std::filesystem::path &model_file, bool classifier,
           const std::vector<int> &limits, Parameters params = {1, .3, 6});

std::vector<double> classifier_fold_accuracy(const SideData &data, int folds,
                                             std::vector<int> &signals);
void shuffle_indices(std::vector<int> &order, LegacyNumpyRandom &rng);

std::vector<float> regress(const SideData &data, int split, int end,
                           int rounds);

struct ForecastScores {
  std::vector<double> five, ten;
  std::vector<int> test_rows, holdout, signals;
};

SideData load_side_data(const std::filesystem::path &input,
                        const std::string &asset, bool shift_for_oos = true);
std::vector<int> permutation(int size, std::uint32_t seed);
ForecastScores forecast_side(const SideData &data,
                             const std::filesystem::path &output,
                             const std::string &asset,
                             std::uint32_t holdout_seed = 7);
} // namespace tradeswift::forecast
