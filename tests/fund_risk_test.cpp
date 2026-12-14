#include "../cpp/fund_risk.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <cmath>
#include <fstream>
#include <stdexcept>
using namespace tradeswift::funds;

void check(const RiskMatrix &actual, const RiskMatrix &expected) {
  if (actual.size() != expected.size())
    throw std::runtime_error("wrong row count");
  for (size_t t = 0; t < actual.size(); ++t) {
    if (actual[t].size() != expected[t].size())
      throw std::runtime_error("wrong column count");
    for (size_t j = 0; j < actual[t].size(); ++j)
      if (!(std::abs(actual[t][j] - expected[t][j]) < 1e-14))
        throw std::runtime_error("wrong EWMA value");
  }
}
int main() {
  std::ifstream input("tests/fixtures/fund-risk.json");
  nlohmann::json fixture;
  input >> fixture;
  auto rows = fixture.at("returns").get<RiskMatrix>();
  for (auto key : {"var", "vol", "covariance", "daily_to_anual_vol",
                   "weekly_to_anual_vol", "montly_to_anual_vol"})
    check(ewma_risk_measure(rows, .87, key), fixture.at(key).get<RiskMatrix>());
  auto sequence = daily_ewma_covariances(rows, .87);
  if (sequence.size() != rows.size())
    throw std::runtime_error("missing covariance matrix");
  for (size_t t = 0; t < sequence.size(); ++t)
    check(sequence[t], fixture.at("daily").at(t).get<RiskMatrix>());
  check(ewma_risk_measure({{NAN, NAN}, {1, 2}, {NAN, 3}, {2, 4}}, .5),
        {{1, 4}, {2.5, 10}});
  try {
    ewma_risk_measure({{1, NAN}});
  } catch (const std::invalid_argument &) {
    return 0;
  }
  throw std::runtime_error("accepted incomplete first row");
}
