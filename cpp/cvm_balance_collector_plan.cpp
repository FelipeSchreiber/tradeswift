#include "cvm_balance_collector_plan.hpp"

#include <algorithm>
#include <chrono>
#include <cctype>
#include <ctime>
#include <iomanip>
#include <sstream>
#include <set>
#include <stdexcept>

namespace tradeswift::cvm {
namespace {
std::string lower(std::string s){std::transform(s.begin(),s.end(),s.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));});return s;}
std::string upper(std::string s){std::transform(s.begin(),s.end(),s.begin(),[](unsigned char c){return static_cast<char>(std::toupper(c));});return s;}
std::string basename(std::string s){std::replace(s.begin(),s.end(),'\\','/');const auto pos=s.find_last_of('/');return pos==std::string::npos?s:s.substr(pos+1);}
std::optional<std::time_t> http_date(const std::string& text){if(text.empty())return std::nullopt;std::tm tm{};std::istringstream input(text);input>>std::get_time(&tm,"%a, %d %b %Y %H:%M:%S GMT");if(input.fail())return std::nullopt;return timegm(&tm);}
std::time_t local_mtime(const std::filesystem::path& path){const auto file_time=std::filesystem::last_write_time(path);const auto system_time=std::chrono::time_point_cast<std::chrono::system_clock::duration>(file_time-std::filesystem::file_time_type::clock::now()+std::chrono::system_clock::now());return std::chrono::system_clock::to_time_t(system_time);}
}
std::string balance_zip_url(const std::string& input,int year){const auto doc=upper(input);if(doc!="DFP"&&doc!="ITR")throw std::invalid_argument("doc must be DFP or ITR");return "https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/"+doc+"/DADOS/"+lower(doc)+"_cia_aberta_"+std::to_string(year)+".zip";}
std::string balance_index_name(const std::string& doc,int year){return lower(doc)+"_cia_aberta_"+std::to_string(year)+".csv";}
std::vector<std::string> balance_expected_members(const std::string& doc,int year,const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes){std::vector<std::string> result{balance_index_name(doc,year)};if(statements)for(const auto& statement:*statements)for(const auto& scope:scopes)result.push_back(lower(doc)+"_cia_aberta_"+upper(statement)+"_"+lower(scope)+"_"+std::to_string(year)+".csv");return result;}
bool balance_wanted_member(const std::string& input,const std::string& doc,int year,const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes){const auto name=basename(input);if(name==balance_index_name(doc,year))return true;if(!statements)return name.size()>=4&&name.substr(name.size()-4)==".csv";for(const auto& statement:*statements)for(const auto& scope:scopes)if(name.find("_"+upper(statement)+"_"+lower(scope)+"_")!=std::string::npos)return true;return false;}
std::vector<BalancePlanRow> plan_balance_downloads(const std::vector<std::string>& docs,const std::map<std::string,std::vector<int>>& years,const std::filesystem::path& root,std::optional<int> start,std::optional<int> end,const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes,const BalanceRemoteMap& remote,const BalanceManifestMap& manifest,int current_year,int refresh_years,bool full_mode){
  const int refresh_from=current_year-refresh_years+1;const std::set<std::string> downloads{"new","missing","refresh","changed","full"};std::vector<BalancePlanRow> result;
  for(const auto& raw_doc:docs){const auto doc=upper(raw_doc);auto found_years=years.find(raw_doc);if(found_years==years.end())found_years=years.find(doc);if(found_years==years.end())continue;
    for(int year:found_years->second){const bool in_window=(!start||year>=*start)&&(!end||year<=*end);const auto out=root/doc;const auto index=out/balance_index_name(doc,year);const bool has_local=std::filesystem::exists(index);if(!in_window&&!has_local)continue;
      int missing_count=0;for(const auto& member:balance_expected_members(doc,year,statements,scopes))if(!std::filesystem::exists(out/member))++missing_count;
      std::optional<BalanceRemoteMetadata> meta;const auto rem=remote.find(doc);if(rem!=remote.end()){const auto item=rem->second.find(year);if(item!=rem->second.end())meta=item->second;}
      std::optional<long long> bytes=meta?meta->zip_bytes:std::nullopt;bool has_manifest=false;std::optional<long long> recorded;const auto man=manifest.find(doc);if(man!=manifest.end()){const auto item=man->second.find(year);if(item!=man->second.end()){has_manifest=true;recorded=item->second;}}
      std::string decision,reason;
      if(full_mode&&in_window){decision="full";reason="modo full";}
      else if(!has_local){decision="new";reason="ainda nao baixado";}
      else if(missing_count){decision="missing";reason="faltam "+std::to_string(missing_count)+" arquivo(s)";}
      else if(year>=refresh_from){decision="refresh";reason="ano recente (ultimos "+std::to_string(refresh_years)+")";}
      else if(!meta){decision="skip";reason="HEAD falhou; mantendo local";}
      else if(has_manifest){if(recorded!=bytes){decision="changed";reason="zip mudou na CVM";}else{decision="skip";reason="em dia";}}
      else{const auto remote_time=http_date(meta->last_modified);if(remote_time&&local_mtime(index)>=*remote_time){decision="adopt";reason="local mais novo que o zip; registrando no manifesto";}else{decision="changed";reason="local mais antigo que o zip da CVM";}}
      result.push_back({doc,decision,reason,year,downloads.find(decision)!=downloads.end(),bytes});
    }
  }
  return result;
}
}
