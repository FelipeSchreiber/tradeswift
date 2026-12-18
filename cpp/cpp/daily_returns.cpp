#include "daily_returns.hpp"

#include "csv.hpp"

#include <algorithm>
#include <cmath>
#include <fstream>
#include <iomanip>
#include <iterator>
#include <stdexcept>
#include <string>
#include <map>
#include <cctype>

namespace tradeswift::etl {
namespace {
std::string quote_csv(const std::string& value) {
  if (value.find_first_of(",\"\r\n") == std::string::npos) return value;
  std::string result = "\"";
  for (char ch : value) { if (ch == '"') result.push_back('"'); result.push_back(ch); }
  result.push_back('"');
  return result;
}
}

std::vector<ReturnPoint> calculate_daily_returns(const std::vector<PricePoint>& prices) {
  std::vector<ReturnPoint> returns;
  std::optional<double> previous;
  for (const auto& point : prices) {
    auto close = point.close;
    if (close && std::isnan(*close)) close.reset();
    const auto effective = close ? close : previous;
    if (previous && effective) {
      const double value = *effective / *previous - 1.0;
      if (!std::isnan(value)) returns.push_back({point.date, value});
    }
    if (effective) previous = effective;
  }
  return returns;
}

std::vector<ReturnPoint> calculate_daily_returns_csv(const std::filesystem::path& input_path,
                                                     const std::filesystem::path& output_path) {
  std::ifstream input(input_path, std::ios::binary);
  if (!input) throw std::runtime_error("cannot read price CSV: " + input_path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {});
  const auto rows = parse_csv(content);
  if (rows.empty()) throw std::invalid_argument("Price CSV must contain date and C columns");
  const auto date_it = std::find(rows.front().begin(), rows.front().end(), "date");
  const auto close_it = std::find(rows.front().begin(), rows.front().end(), "C");
  if (date_it == rows.front().end() || close_it == rows.front().end())
    throw std::invalid_argument("Price CSV must contain date and C columns");
  const auto date_column = static_cast<std::size_t>(date_it - rows.front().begin());
  const auto close_column = static_cast<std::size_t>(close_it - rows.front().begin());
  std::vector<PricePoint> prices;
  for (std::size_t i = 1; i < rows.size(); ++i) {
    if (rows[i].size() <= std::max(date_column, close_column)) throw std::invalid_argument("malformed price CSV row");
    std::string date = rows[i][date_column];
    if (date.size() >= 10 && date[4] == '-' && date[7] == '-') date.resize(10);
    const std::string raw = rows[i][close_column];
    std::optional<double> close;
    std::string lowered = raw;
    std::transform(lowered.begin(), lowered.end(), lowered.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    if (!raw.empty() && lowered != "nan" && lowered != "na") {
      try {
        std::size_t used = 0;
        const double value = std::stod(raw, &used);
        if (used != raw.size()) throw std::runtime_error("Invalid close value: " + raw);
        close = value;
      } catch (const std::invalid_argument&) { throw std::runtime_error("Invalid close value: " + raw); }
      catch (const std::out_of_range&) { throw std::runtime_error("Invalid close value: " + raw); }
    }
    prices.push_back({date, close});
  }
  auto returns = calculate_daily_returns(prices);
  if (output_path.has_parent_path()) std::filesystem::create_directories(output_path.parent_path());
  std::ofstream output(output_path, std::ios::binary);
  if (!output) throw std::runtime_error("cannot write returns CSV: " + output_path.string());
  output << "date,return\n" << std::setprecision(17);
  for (const auto& point : returns) output << quote_csv(point.date) << ',' << point.value << '\n';
  return returns;
}

std::vector<ReturnPoint> calculate_daily_returns_asset(const std::filesystem::path& directory,
                                                       const std::string& asset) {
  if (asset.empty() || !std::all_of(asset.begin(), asset.end(), [](unsigned char c) {
        return std::isalnum(c) || c == '_' || c == '-';
      })) throw std::invalid_argument("Invalid asset name: " + asset);
  return calculate_daily_returns_csv(directory / ("price_data_" + asset + ".csv"),
                                     directory / ("returns_data_" + asset + ".csv"));
}

PolicySignalFiles split_policy_signals(const std::filesystem::path& input_path,
                                       const std::filesystem::path& output_directory) {
  std::ifstream input(input_path, std::ios::binary);
  if (!input) throw std::runtime_error("cannot read policy CSV: " + input_path.string());
  const std::string content((std::istreambuf_iterator<char>(input)), {});
  const auto rows = parse_csv(content);
  if (rows.empty()) throw std::invalid_argument("Input CSV must contain date, copom, and fomc columns");
  auto locate = [&](const std::string& name) {
    const auto found = std::find(rows.front().begin(), rows.front().end(), name);
    if (found == rows.front().end()) throw std::invalid_argument("Input CSV must contain date, copom, and fomc columns");
    return static_cast<std::size_t>(found - rows.front().begin());
  };
  const auto date_column = locate("date"), copom_column = locate("copom"), fomc_column = locate("fomc");
  std::filesystem::create_directories(output_directory);
  PolicySignalFiles result{output_directory / "copom_data.csv", output_directory / "fomc_data.csv"};
  std::ofstream copom(result.copom, std::ios::binary), fomc(result.fomc, std::ios::binary);
  if (!copom || !fomc) throw std::runtime_error("cannot write policy signal files");
  copom << "date,signal\n"; fomc << "date,signal\n";
  for (std::size_t i=1;i<rows.size();++i) {
    const auto& row = rows[i];
    if (row.size() <= std::max({date_column,copom_column,fomc_column}))
      throw std::invalid_argument("malformed policy CSV row");
    copom << quote_csv(row[date_column]) << ',' << quote_csv(row[copom_column]) << '\n';
    fomc << quote_csv(row[date_column]) << ',' << quote_csv(row[fomc_column]) << '\n';
  }
  return result;
}

std::vector<DifferenceRow> first_difference(const std::vector<DifferenceRow>& rows,
                                            const std::vector<std::string>& columns) {
  std::vector<DifferenceRow> result;
  result.reserve(rows.size());
  for (std::size_t i=0;i<rows.size();++i) {
    DifferenceRow difference{rows[i].date, {}};
    for (const auto& column : columns) {
      const auto current = rows[i].values.find(column);
      const auto previous = i == 0 ? rows[i].values.end() : rows[i-1].values.find(column);
      if (i == 0 || current == rows[i].values.end() || previous == rows[i-1].values.end() ||
          !current->second || !previous->second || std::isnan(*current->second) || std::isnan(*previous->second)) {
        difference.values[column] = std::nullopt;
      } else {
        difference.values[column] = *current->second - *previous->second;
      }
    }
    result.push_back(std::move(difference));
  }
  return result;
}

std::vector<OhlcBar> aggregate_daily_ohlc(const std::vector<PriceTick>& ticks) {
  std::map<std::string, std::vector<PriceTick>> groups;
  for (const auto& tick : ticks) {
    if (tick.date.empty() || tick.timestamp.empty())
      throw std::invalid_argument("date and timestamp are required");
    groups[tick.date].push_back(tick);
  }
  std::vector<OhlcBar> result;
  result.reserve(groups.size());
  for (auto& [date, rows] : groups) {
    std::stable_sort(rows.begin(), rows.end(), [](const PriceTick& left, const PriceTick& right) {
      return left.timestamp < right.timestamp;
    });
    std::optional<double> high, low;
    for (const auto& row : rows) {
      if (row.high && !std::isnan(*row.high)) high = high ? std::max(*high, *row.high) : row.high;
      if (row.low && !std::isnan(*row.low)) low = low ? std::min(*low, *row.low) : row.low;
    }
    result.push_back({date, rows.front().open, high, low, rows.back().close});
  }
  return result;
}
}
