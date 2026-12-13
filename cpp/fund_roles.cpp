#include "fund_roles.hpp"

#include <algorithm>
#include <cmath>
#include <map>
#include <set>
#include <stdexcept>

namespace tradeswift::funds {
std::vector<FundRole> build_role_table(
    std::vector<std::string> universe,
    const std::vector<std::pair<std::string, std::vector<FundPositionTotal>>>& positions) {
  std::sort(universe.begin(), universe.end());
  std::map<std::string, const std::vector<FundPositionTotal>*> lookup;
  for (const auto& [cnpj, totals] : positions) lookup[cnpj] = &totals;
  std::set<std::string> masters;
  std::vector<FundRole> preliminary;
  preliminary.reserve(universe.size());
  for (const auto& cnpj : universe) {
    const auto found = lookup.find(cnpj);
    const auto* destinations = found == lookup.end() ? nullptr : found->second;
    double total = 0.0;
    if (destinations) for (const auto& position : *destinations) total += position.value;
    if (!destinations || destinations->empty() || total <= 0.0) {
      preliminary.push_back({cnpj, false, false, 0.0, "", false, false, ""});
      continue;
    }
    const auto top = std::max_element(destinations->begin(), destinations->end(), [](const auto& left, const auto& right) {
      return left.value < right.value;
    });
    const double percentage = std::nearbyint(top->value / total * 10000.0) / 100.0;
    const bool feeder = percentage >= kConcentrationThreshold;
    if (feeder) masters.insert(top->destination);
    preliminary.push_back({cnpj, true, true, percentage, top->destination, feeder, false, ""});
  }
  for (auto& row : preliminary) {
    row.master = masters.find(row.cnpj) != masters.end();
    row.label = row.feeder && row.master ? "Feeder+Master" : row.master ? "Master" : row.feeder ? "Feeder"
        : row.has_cda_position ? "Principal (diversificado)" : "Principal (sem posicao em cotas)";
  }
  return preliminary;
}
}
