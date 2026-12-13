#pragma once

#include <filesystem>
#include <map>
#include <optional>
#include <string>
#include <vector>

namespace tradeswift::cvm {
struct BalanceRemoteMetadata { std::optional<long long> zip_bytes; std::string etag,last_modified; };
struct BalancePlanRow { std::string doc,decision,reason; int year; bool download; std::optional<long long> zip_bytes; };
using BalanceRemoteMap=std::map<std::string,std::map<int,std::optional<BalanceRemoteMetadata>>>;
using BalanceManifestMap=std::map<std::string,std::map<int,std::optional<long long>>>;
std::string balance_zip_url(const std::string& doc,int year);
std::string balance_index_name(const std::string& doc,int year);
std::vector<std::string> balance_expected_members(const std::string& doc,int year,
    const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes);
bool balance_wanted_member(const std::string& name,const std::string& doc,int year,
    const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes);
std::vector<BalancePlanRow> plan_balance_downloads(const std::vector<std::string>& docs,
    const std::map<std::string,std::vector<int>>& available_years,const std::filesystem::path& destination_root,
    std::optional<int> start_year,std::optional<int> end_year,
    const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes,
    const BalanceRemoteMap& remote,const BalanceManifestMap& manifest,int current_year,int refresh_years,bool full_mode);
}
