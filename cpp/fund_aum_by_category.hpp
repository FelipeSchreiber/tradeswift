#pragma once

#include <map>
#include <optional>
#include <string>
#include <vector>

namespace tradeswift::funds {
inline constexpr const char* kFundAumUnknown = "DESCONHECIDO";
inline constexpr const char* kFofCategory = "FoF (diversificado)";
struct SnapshotInput { std::string cnpj, date, corrected_type; };
struct FundSnapshot { std::string cnpj, date, year_month, corrected_type; };
struct NavSnapshot { std::string cnpj, date, year_month, corrected_type; std::optional<double> aum; };
struct CdaPosition { std::string investor, date, application_type; std::optional<double> market_value; };
struct AumCategoryRow {
  std::string cnpj, year_month, category, role;
  bool feeder;
  std::optional<double> aum;
};

std::vector<FundSnapshot> closing_snapshots(const std::vector<SnapshotInput>& rows);
std::vector<NavSnapshot> attach_patrimony(const std::vector<FundSnapshot>& snapshots,
                                          const std::vector<NavSnapshot>& source_rows);
std::map<std::pair<std::string, std::string>, double> monthly_cotas_totals(
    const std::vector<CdaPosition>& rows);
std::vector<AumCategoryRow> split_feeders_by_month(
    const std::vector<AumCategoryRow>& rows,
    const std::map<std::pair<std::string, std::string>, double>& monthly_cotas);
std::vector<AumCategoryRow> split_fof_by_month(
    const std::vector<AumCategoryRow>& rows,
    const std::map<std::pair<std::string, std::string>, double>& monthly_cotas);
}
