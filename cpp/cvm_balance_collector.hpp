#pragma once

#include "cvm_balance_collector_plan.hpp"

#include <filesystem>
#include <optional>
#include <string>
#include <vector>

namespace tradeswift::cvm {
struct BalanceCollectorOptions {
  std::vector<std::string> docs{"DFP"};
  std::filesystem::path destination_root;
  std::optional<int> start_year,end_year;
  std::optional<std::vector<std::string>> statements{std::vector<std::string>{"BPA","BPP","DRE","DVA"}};
  std::vector<std::string> scopes{"con","ind"};
  int current_year=0,refresh_years=2;
  bool full_mode=false,dry_run=false;
};
struct BalanceCollectorResult { std::vector<BalancePlanRow> plan; int downloaded=0; };

std::vector<int> list_balance_years(const std::string& doc,const std::string& base_url,int current_year);
BalanceCollectorResult run_balance_collector(const BalanceCollectorOptions& options,
    const std::string& base_url="https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC");
}
