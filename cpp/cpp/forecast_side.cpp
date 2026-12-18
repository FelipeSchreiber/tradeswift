#include "forecast_side.hpp"
#include "csv_reader.hpp"
#include "legacy_numpy_random.hpp"
#include <c_api.h>

#include <algorithm>
#include <cmath>
#include <fstream>
#include <limits>
#include <numeric>
#include <set>
#include <stdexcept>

namespace tradeswift::forecast {
namespace {
namespace fs = std::filesystem;
using Row = std::vector<std::string>;

size_t column(const Row &row, const std::string &name) {
  auto it = std::find(row.begin(), row.end(), name);
  if (it == row.end())
    throw std::invalid_argument("missing column " + name);
  return it - row.begin();
}
bool missing(const std::string &value) {
  return value.empty() || value == "nan" || value == "NaN" || value == "NA" ||
         value == "N/A" || value == "null" || value == "None";
}
double numeric(const std::string &value) {
  size_t length;
  double result = std::stod(value, &length);
  if (length != value.size() || !std::isfinite(result))
    throw std::invalid_argument("non-numeric forecast value");
  return result;
}
struct Table {
  Row names;
  std::vector<Row> rows;
  size_t date;
  explicit Table(const fs::path &file) {
    std::ifstream in(file);
    if (!read_csv_record(in, names))
      throw std::runtime_error("cannot read " + file.string());
    date = column(names, "date");
    Row row;
    while (read_csv_record(in, row)) {
      if (row.size() == 1 && row.front().empty())
        continue;
      if (row.size() != names.size())
        throw std::invalid_argument("forecast CSV row width mismatch");
      rows.push_back(std::move(row));
    }
  }
  void drop_missing() {
    rows.erase(std::remove_if(rows.begin(), rows.end(),
                              [](const auto &r) {
                                return std::any_of(r.begin(), r.end(), missing);
                              }),
               rows.end());
  }
};

void check(int status) {
  if (status != 0)
    throw std::runtime_error(XGBGetLastError());
}
struct Matrix {
  DMatrixHandle handle = nullptr;
  Matrix(const SideData &data, const std::vector<int> &indices) {
    const auto width = data.features.front().size();
    std::vector<float> values;
    values.reserve(width * indices.size());
    for (int i : indices) {
      const auto &row = data.features[i];
      if (row.size() != width)
        throw std::invalid_argument("ragged forecast data");
      values.insert(values.end(), row.begin(), row.end());
    }
    check(XGDMatrixCreateFromMat_omp(values.data(), indices.size(), width,
                                     std::numeric_limits<float>::quiet_NaN(),
                                     &handle, 1));
  }
  Matrix(const Matrix &) = delete;
  ~Matrix() { XGDMatrixFree(handle); }
};
struct Model {
  BoosterHandle handle = nullptr;
  explicit Model(const Matrix &training) {
    check(XGBoosterCreate(&training.handle, 1, &handle));
  }
  Model(const Model &) = delete;
  ~Model() { XGBoosterFree(handle); }
};

} // namespace

void validate_training_fold(const SideData &data, const std::vector<int> &rows,
                            int fold) {
  if (data.features.size() != data.labels.size() || rows.empty() ||
      data.features.empty())
    throw std::invalid_argument("misaligned training data");
  std::set<float> targets;
  for (int i : rows) {
    float value = data.labels.at(i);
    if (!std::isnan(value))
      targets.insert(value);
  }
  if (targets.size() == 1)
    throw std::invalid_argument("constant training target in fold " +
                                std::to_string(fold + 1));
  std::vector<std::set<float>> columns(data.features.front().size());
  for (const auto &row : data.features) {
    if (row.size() != columns.size())
      throw std::invalid_argument("ragged forecast data");
    for (size_t j = 0; j < row.size(); ++j)
      if (columns[j].size() < 2 && !std::isnan(row[j]))
        columns[j].insert(row[j]);
  }
  for (auto &values : columns)
    if (values.size() == 1)
      throw std::invalid_argument("constant feature");
}

std::vector<std::vector<float>>
predict_at(const SideData &data, const std::vector<int> &train,
           const std::vector<int> &test, const fs::path &model_file,
           bool classifier, const std::vector<int> &limits, Parameters params) {
  if (limits.empty() || limits.front() < 1 ||
      !std::is_sorted(limits.begin(), limits.end()))
    throw std::invalid_argument("invalid boosting rounds");
  Matrix training(data, train), validation(data, test);
  std::vector<float> labels;
  for (auto i : train)
    labels.push_back(data.labels[i]);
  check(XGDMatrixSetFloatInfo(training.handle, "label", labels.data(),
                              labels.size()));
  Model model(training);
  check(XGBoosterSetParam(model.handle, "objective",
                          params.classes > 2 ? "multi:softmax"
                          : classifier       ? "binary:logistic"
                                             : "reg:squarederror"));
  if (params.classes > 2)
    check(XGBoosterSetParam(model.handle, "num_class",
                            std::to_string(params.classes).c_str()));
  check(XGBoosterSetParam(model.handle, "nthread", "1"));
  check(XGBoosterSetParam(model.handle, "tree_method", "hist"));
  check(XGBoosterSetParam(model.handle, "colsample_bytree",
                          std::to_string(params.sample).c_str()));
  check(XGBoosterSetParam(model.handle, "learning_rate",
                          std::to_string(params.rate).c_str()));
  check(XGBoosterSetParam(model.handle, "max_depth",
                          std::to_string(params.depth).c_str()));
  for (int i = 0; i < limits.back(); ++i)
    check(XGBoosterUpdateOneIter(model.handle, i, training.handle));
  if (!model_file.empty())
    check(XGBoosterSaveModel(model.handle, model_file.c_str()));
  std::vector<std::vector<float>> predictions;
  for (int limit : limits) {
    const bst_ulong *shape = nullptr;
    bst_ulong dimensions = 0;
    const float *probabilities = nullptr;
    auto config =
        R"({"type":0,"training":false,"iteration_begin":0,"iteration_end":)" +
        std::to_string(limit) + R"(,"strict_shape":false})";
    check(XGBoosterPredictFromDMatrix(model.handle, validation.handle,
                                      config.c_str(), &shape, &dimensions,
                                      &probabilities));
    if (dimensions != 1 || shape[0] != test.size())
      throw std::runtime_error("unexpected prediction shape");
    predictions.emplace_back(probabilities, probabilities + test.size());
  }
  return predictions;
}

namespace {
std::vector<int> classify(const SideData &data, const std::vector<int> &train,
                          const std::vector<int> &test,
                          const fs::path &model_file = {}) {
  std::vector<int> result;
  auto predictions = predict_at(data, train, test, model_file, true, {100});
  for (float probability : predictions.front())
    result.push_back(probability > .5f);
  return result;
}

} // namespace

std::vector<double> classifier_fold_accuracy(const SideData &data, int folds,
                                             std::vector<int> &signals) {
  int n = static_cast<int>(data.labels.size());
  auto order = permutation(n, 7);
  int offset = 0;
  std::vector<double> scores;
  for (int f = 0; f < folds; ++f) {
    std::vector<bool> selected(n);
    int size = n / folds + (f < n % folds);
    for (int i = 0; i < size; ++i)
      selected[order[offset++]] = true;
    // sklearn KFold uses the shuffled indices as a mask in original row order.
    std::vector<int> train, test;
    for (int i = 0; i < n; ++i)
      (selected[i] ? test : train).push_back(i);
    auto predictions = classify(data, train, test);
    int correct = 0;
    for (int i = 0; i < size; ++i) {
      signals[test[i]] = predictions[i];
      if (predictions[i] == data.labels[test[i]])
        ++correct;
    }
    scores.push_back(static_cast<double>(correct) / size);
  }
  return scores;
}

std::vector<float> regress(const SideData &data, int split, int end,
                           int rounds) {
  if (split < 1 || end <= split ||
      static_cast<size_t>(end) > data.features.size() ||
      data.labels.size() != data.features.size() || rounds < 1)
    throw std::invalid_argument("invalid regression split");
  std::vector<int> train(split), test(end - split);
  std::iota(train.begin(), train.end(), 0);
  std::iota(test.begin(), test.end(), split);
  return predict_at(data, train, test, {}, false, {rounds}).front();
}

std::vector<int> permutation(int size, uint32_t seed) {
  if (size < 0)
    throw std::invalid_argument("negative permutation size");
  LegacyNumpyRandom rng(seed);
  std::vector<int> order(size);
  std::iota(order.begin(), order.end(), 0);
  shuffle_indices(order, rng);
  return order;
}

void shuffle_indices(std::vector<int> &order, LegacyNumpyRandom &rng) {
  for (int i = static_cast<int>(order.size()) - 1; i > 0; --i) {
    uint32_t mask = i;
    for (int shift = 1; shift < 32; shift *= 2)
      mask |= mask >> shift;
    uint32_t j;
    do {
      j = rng.next_uint32() & mask;
    } while (j > static_cast<uint32_t>(i));
    std::swap(order[i], order[j]);
  }
}

SideData load_side_data(const fs::path &input, const std::string &asset,
                        bool shift_for_oos) {
  Table x(input / "gathered_data" / (asset + "_x_data.csv")),
      y(input / "price_data" / ("returns_data_" + asset + ".csv"));
  const auto target = column(y.names, "return");
  if (shift_for_oos && !y.rows.empty()) {
    for (size_t i = 1; i < y.rows.size(); ++i)
      y.rows[i - 1][target] = y.rows[i][target];
    y.rows.back()[target].clear();
  }
  x.drop_missing();
  y.drop_missing();
  SideData result;
  std::set<std::string> xdates, ydates;
  for (auto &row : y.rows)
    ydates.insert(row[y.date]);
  std::vector<std::set<double>> distinct(x.names.size());
  for (auto &row : x.rows)
    if (ydates.count(row[x.date])) {
      xdates.insert(row[x.date]);
      auto &features = result.features.emplace_back();
      for (size_t i = 0; i < row.size(); ++i)
        if (i != x.date) {
          double v = numeric(row[i]);
          if (distinct[i].size() < 2)
            distinct[i].insert(v);
          features.push_back(static_cast<float>(v));
        }
    }
  for (size_t i = 0; i < distinct.size(); ++i)
    if (i != x.date && distinct[i].size() == 1)
      throw std::invalid_argument("constant feature " + x.names[i]);
  std::set<double> targets;
  for (auto &row : y.rows)
    if (xdates.count(row[y.date])) {
      double v = numeric(row[y.date == 0 ? 1 : 0]);
      targets.insert(v);
      result.labels.push_back(v > 0 ? 1.f : 0.f);
      result.dates.push_back(row[y.date]);
    }
  if (targets.size() == 1)
    throw std::invalid_argument("constant target");
  if (result.labels.size() != result.features.size())
    throw std::invalid_argument("different numbers of feature and target rows");
  return result;
}

ForecastScores forecast_side(const SideData &data, const fs::path &output,
                             const std::string &asset, uint32_t holdout_seed) {
  if (data.labels.size() < 10 || data.features.size() != data.labels.size() ||
      data.dates.size() != data.labels.size() || data.features.front().empty())
    throw std::invalid_argument("ten-fold classification requires at least ten "
                                "aligned nonempty observations");
  fs::create_directories(output);
  ForecastScores scores;
  scores.signals.resize(data.labels.size());
  scores.five = classifier_fold_accuracy(data, 5, scores.signals);
  auto order = permutation(data.labels.size(), holdout_seed);
  auto split = order.begin() + static_cast<int>(std::ceil(.33 * order.size()));
  scores.test_rows.assign(order.begin(), split);
  scores.holdout = classify(data, {split, order.end()}, scores.test_rows,
                            output / ("model_" + asset + ".ubj"));
  scores.ten = classifier_fold_accuracy(data, 10, scores.signals);
  std::ofstream file(output / ("market_forecast_" + asset + ".csv"));
  file.exceptions(std::ios::badbit | std::ios::failbit);
  file << "date,signal\n";
  for (size_t i = 0; i < data.dates.size(); ++i)
    file << csv_cell(data.dates[i]) << ',' << scores.signals[i] << '\n';
  file.close();
  return scores;
}
} // namespace tradeswift::forecast
