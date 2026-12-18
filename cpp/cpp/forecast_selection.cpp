#include "forecast_selection.hpp"
#include "csv_reader.hpp"
#include "legacy_numpy_random.hpp"
#include <algorithm>
#include <cmath>
#include <fstream>
#include <iomanip>
#include <limits>
#include <numeric>
#include <stdexcept>

namespace tradeswift::forecast {
namespace {
using Json = nlohmann::ordered_json;
using Indices = std::vector<int>;
struct Fold {
  Indices train, test;
};

Indices range(int start, int end, int step = 1) {
  Indices result;
  for (int i = start; i <= end; i += step)
    result.push_back(i);
  return result;
}

Fold split(const Indices &rows, const Indices &folds, int fold) {
  Fold result;
  for (size_t i = 0; i < rows.size(); ++i)
    (folds[i] == fold ? result.test : result.train).push_back(rows[i]);
  return result;
}

// sklearn balances each class by dealing the sorted labels across the folds.
// Classes are encoded in encounter order. Shuffles share a single RNG stream.
std::vector<Fold> stratified(const SideData &data, const Indices &rows, int k,
                             bool shuffle) {
  Indices assignments(rows.size());
  int offset = 0;
  LegacyNumpyRandom rng(7);
  for (float label :
       {data.labels[rows.front()], 1.f - data.labels[rows.front()]}) {
    Indices positions, folds;
    for (size_t i = 0; i < rows.size(); ++i)
      if (data.labels[rows[i]] == label) {
        positions.push_back(i);
        folds.push_back(offset++ % k);
      }
    if (positions.size() < 2)
      throw std::invalid_argument(
          "constant target in stratified training fold");
    std::sort(folds.begin(), folds.end());
    if (shuffle)
      shuffle_indices(folds, rng);
    for (size_t i = 0; i < positions.size(); ++i)
      assignments[positions[i]] = folds[i];
  }
  std::vector<Fold> result;
  for (int f = 0; f < k; ++f)
    result.push_back(split(rows, assignments, f));
  return result;
}

double mse(const SideData &data, const Indices &rows,
           const std::vector<float> &pred, bool classify = false) {
  double sum = 0;
  for (size_t i = 0; i < rows.size(); ++i) {
    double value = classify ? double(pred[i] > .5f) : double(pred[i]);
    double error = value - data.labels[rows[i]];
    sum += error * error;
  }
  return sum / rows.size();
}

Json regression(const SideData &data, const Fold &holdout,
                const std::filesystem::path &output, const std::string &asset) {
  int n = data.labels.size();
  auto order = permutation(n, 7);
  Json report;
  std::vector<float> signals(n);
  for (int k : {5, 10}) {
    Indices assignments(n);
    int offset = 0;
    for (int fold = 0; fold < k; ++fold)
      for (int i = 0; i < n / k + (fold < n % k); ++i)
        assignments[order[offset++]] = fold;
    Json scores = Json::array();
    for (int fold = 0; fold < k; ++fold) {
      auto rows = split(range(0, n - 1), assignments, fold);
      auto values =
          predict_at(data, rows.train, rows.test, {}, false, {100}).front();
      double mean = 0;
      for (size_t i = 0; i < rows.test.size(); ++i) {
        signals[rows.test[i]] = values[i];
        mean += data.labels[rows.test[i]];
      }
      mean /= rows.test.size();
      double error = mse(data, rows.test, values);
      double variance =
          mean * (1 - mean); // The Python regressor also uses sign labels.
      if (rows.test.size() < 2)
        scores.push_back(nullptr);
      else
        scores.push_back(variance == 0 ? double(error == 0)
                                       : 1 - error / variance);
    }
    report[std::to_string(k)] = scores;
  }
  auto values = predict_at(data, holdout.train, holdout.test,
                           output / ("model_" + asset + ".ubj"), false, {100})
                    .front();
  report["test_rows"] = holdout.test;
  report["holdout"] = values;
  report["mse"] = 10000 * mse(data, holdout.test, values);
  report["signals"] = signals;
  for (int row : holdout.test)
    report["truth"].push_back(data.labels[row]);
  std::ofstream file(output / ("market_forecast_" + asset + ".csv"));
  file.exceptions(std::ios::badbit | std::ios::failbit);
  file << "date,signal\n"
       << std::setprecision(std::numeric_limits<float>::max_digits10);
  for (int i = 0; i < n; ++i)
    file << csv_cell(data.dates[i]) << ',' << signals[i] << '\n';
  file.close();
  return report;
}

Json grid_search(const SideData &data, const Fold &holdout,
                 const std::filesystem::path &model, bool sample) {
  validate_training_fold(data, holdout.train, 0);
  auto folds = stratified(data, holdout.train, 5, false);
  Indices limits = range(50, sample ? 100 : 500, 50);
  Json report;
  double best = -std::numeric_limits<double>::infinity();
  int trees = 0;
  Parameters chosen{};
  for (int col : range(3, 10, sample ? 7 : 1))
    for (int lr : range(1, 20, sample ? 19 : 1))
      for (int depth : range(3, sample ? 5 : 11, 2)) {
        Parameters params{col / 10., lr / 100., depth};
        std::vector<double> scores(limits.size());
        for (auto &fold : folds) {
          auto predictions =
              predict_at(data, fold.train, fold.test, {}, true, limits, params);
          for (size_t i = 0; i < limits.size(); ++i)
            scores[i] -= mse(data, fold.test, predictions[i], true);
        }
        for (size_t i = 0; i < limits.size(); ++i) {
          double score = scores[i] / folds.size();
          Json candidate = {{"colsample_bytree", params.sample},
                            {"learning_rate", params.rate},
                            {"max_depth", depth},
                            {"n_estimators", limits[i]}};
          report["params"].push_back(candidate);
          report["scores"].push_back(score);
          if (score > best) {
            best = score;
            report["best"] = candidate;
            chosen = params;
            trees = limits[i];
          }
        }
      }
  // Select the earliest minimum RMSE, stopping after ten non-improving rounds.
  auto stages = predict_at(data, holdout.train, holdout.test, {}, true,
                           range(1, trees), chosen);
  double loss = std::numeric_limits<double>::infinity();
  int rounds = 0;
  for (int i = 0; i < trees && i - rounds < 10; ++i) {
    double error = mse(data, holdout.test, stages[i]);
    if (error < loss) {
      loss = error;
      rounds = i + 1;
    }
  }
  auto final = predict_at(data, holdout.train, holdout.test, model, true,
                          {rounds}, chosen);
  report["rounds"] = rounds;
  for (float p : final.front())
    report["holdout"].push_back(int(p > .5f));
  auto full = stratified(data, range(0, data.labels.size() - 1), 10, true);
  for (int depth : range(1, 9, 2)) {
    chosen.depth = depth;
    double total = 0;
    for (auto &fold : full) {
      auto values =
          predict_at(data, fold.train, fold.test, {}, true, {trees}, chosen)
              .front();
      double sum = 0;
      constexpr double eps = std::numeric_limits<float>::epsilon();
      for (size_t i = 0; i < values.size(); ++i) {
        double p = std::clamp(double(values[i]), eps, 1 - eps);
        sum += std::log(data.labels[fold.test[i]] ? p : 1 - p);
      }
      total += sum / fold.test.size();
    }
    report["depth_scores"].push_back(total / full.size());
  }
  return report;
}
} // namespace

Json select_model(const SideData &data, const std::filesystem::path &output,
                  const std::string &asset, const std::string &mode) {
  int n = data.labels.size();
  if (n < 10 || data.features.size() != data.labels.size() ||
      data.dates.size() != data.labels.size() || data.features.front().empty())
    throw std::invalid_argument(
        "model selection requires ten aligned nonempty observations");
  auto order = permutation(n, 7);
  auto it = order.begin() + static_cast<int>(std::ceil(.33 * n));
  Fold holdout{{it, order.end()}, {order.begin(), it}};
  std::filesystem::create_directories(output);
  if (mode == "regression")
    return regression(data, holdout, output, asset);
  if (mode != "grid" && mode != "grid-sample")
    throw std::invalid_argument("unknown selection mode");
  return grid_search(data, holdout, output / ("model_" + asset + ".ubj"),
                     mode == "grid-sample");
}
} // namespace tradeswift::forecast
