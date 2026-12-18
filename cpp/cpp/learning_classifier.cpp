#include "../third_party/nlohmann/json.hpp"
#include "csv_reader.hpp"
#include "forecast_side.hpp"
#include <algorithm>
#include <cmath>
#include <fstream>
#include <iostream>
#include <numeric>
#include <set>
#include <stdexcept>

namespace {
using namespace tradeswift::forecast;
using Json = nlohmann::ordered_json;
Json classify_file(const std::filesystem::path &file,
                   const std::filesystem::path &output) {
  std::ifstream input(file);
  std::vector<std::string> row, labels;
  SideData data;
  while (tradeswift::read_csv_record(input, row)) {
    if (row.size() == 1 && row.front().empty())
      continue;
    if ((row.size() != 5 && row.size() != 9) || row.back().empty())
      throw std::invalid_argument(
          "expected four or eight features and a label");
    std::vector<float> features;
    for (size_t j = 0; j + 1 < row.size(); ++j) {
      size_t end;
      float value = std::stof(row[j], &end);
      if (end != row[j].size() || !std::isfinite(value))
        throw std::invalid_argument("invalid feature");
      features.push_back(value);
    }
    data.features.push_back(features);
    labels.push_back(row.back());
  }
  std::set<std::string> names(labels.begin(), labels.end());
  if (labels.size() < 10 || names.size() < 2)
    throw std::invalid_argument(
        "expected ten observations and at least two classes");
  for (const auto &label : labels)
    data.labels.push_back(std::distance(names.begin(), names.find(label)));
  int n = labels.size();
  auto order = permutation(n, 7);
  auto split = order.begin() + static_cast<int>(std::ceil(.33 * n));
  std::vector<int> train(split, order.end()), test(order.begin(), split);
  Parameters config{1, .3, 6, static_cast<int>(names.size())};
  auto values = predict_at(data, train, test, {}, true, {100}, config).front();
  Json report = {{"classes", names}};
  int correct = 0;
  for (size_t i = 0; i < test.size(); ++i) {
    int label = names.size() == 2 ? int(values[i] > .5f) : int(values[i]);
    report["predictions"].push_back(label);
    if (label == data.labels[test[i]])
      ++correct;
  }
  report["accuracy"] = double(correct) / test.size();
  if (names.size() == 2) {
    std::vector<int> signals(n);
    report["fold_scores"] = classifier_fold_accuracy(data, 10, signals);
  }
  std::filesystem::create_directories(output);
  auto model = output / "classifier.json";
  std::iota(order.begin(), order.end(), 0);
  predict_at(data, order, {0}, model, true, {100}, config);
  std::ifstream saved(model);
  report["tree"] = Json::parse(saved)
                       .at("learner")
                       .at("gradient_booster")
                       .at("model")
                       .at("trees")
                       .at(1);
  return report;
}
} // namespace
int main(int argc, char **argv) {
  try {
    if (argc != 3)
      throw std::invalid_argument(
          "Usage: learning-classifier <data.csv> <output_dir>");
    std::cout << classify_file(argv[1], argv[2]).dump() << '\n';
  } catch (const std::exception &e) {
    std::cerr << e.what() << '\n';
    return 2;
  }
}
