#include "fund_roles.hpp"

#include <algorithm>
#include <charconv>
#include <map>
#include <set>
#include <stdexcept>

namespace tradeswift::funds {
std::vector<FundRole> build_role_table(std::vector<std::string> universe,
                                       const FundPositions &positions) {
  std::sort(universe.begin(), universe.end());
  std::map<std::string, const std::vector<FundPositionTotal> *> lookup;
  for (const auto &[cnpj, totals] : positions)
    lookup[cnpj] = &totals;
  std::set<std::string> masters;
  std::vector<FundRole> preliminary;
  preliminary.reserve(universe.size());
  for (const auto &cnpj : universe) {
    const auto found = lookup.find(cnpj);
    const auto *destinations = found == lookup.end() ? nullptr : found->second;
    double total = 0.0;
    if (destinations)
      for (const auto &position : *destinations)
        total += position.value;
    if (!destinations || destinations->empty() || total <= 0.0) {
      preliminary.push_back({cnpj, false, false, 0.0, "", false, false, ""});
      continue;
    }
    const auto top =
        std::max_element(destinations->begin(), destinations->end(),
                         [](const auto &left, const auto &right) {
                           return left.value < right.value;
                         });
    // Round the binary percentage as Python round(x, 2) before applying the
    // threshold.
    char buffer[320];
    auto end =
        std::to_chars(buffer, buffer + sizeof(buffer),
                      top->value / total * 100., std::chars_format::fixed, 2);
    if (end.ec != std::errc{})
      throw std::overflow_error("invalid concentration percentage");
    double percentage;
    if (std::from_chars(buffer, end.ptr, percentage).ec != std::errc{})
      throw std::overflow_error("invalid concentration percentage");
    const bool feeder = percentage >= kConcentrationThreshold;
    if (feeder)
      masters.insert(top->destination);
    preliminary.push_back(
        {cnpj, true, true, percentage, top->destination, feeder, false, ""});
  }
  for (auto &row : preliminary) {
    row.master = masters.find(row.cnpj) != masters.end();
    row.label = row.feeder && row.master ? "Feeder+Master"
                : row.master             ? "Master"
                : row.feeder             ? "Feeder"
                : row.has_cda_position   ? "Principal (diversificado)"
                                         : "Principal (sem posicao em cotas)";
  }
  return preliminary;
}
} // namespace tradeswift::funds
