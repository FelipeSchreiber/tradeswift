#include "cvm_balance_collector.hpp"

#include "cvm_balance_collector_archive.hpp"
#include "../third_party/nlohmann/json.hpp"

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <cstdlib>
#include <ctime>
#include <fstream>
#include <regex>
#include <sstream>
#include <stdexcept>
#include <sys/wait.h>

namespace tradeswift::cvm {
namespace {
using Json=nlohmann::json;
std::string lower(std::string value){std::transform(value.begin(),value.end(),value.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));});return value;}
std::string upper(std::string value){std::transform(value.begin(),value.end(),value.begin(),[](unsigned char c){return static_cast<char>(std::toupper(c));});return value;}
std::string quote(const std::string& value){std::string out="'";for(char c:value){if(c=='\'')out+="'\\''";else out+=c;}return out+'\'';}
std::string trim(std::string value){while(!value.empty()&&(value.back()=='\r'||value.back()=='\n'||value.back()==' '))value.pop_back();std::size_t i=0;while(i<value.size()&&value[i]==' ')++i;return value.substr(i);}
std::optional<std::string> capture(const std::string& command){FILE* pipe=popen(command.c_str(),"r");if(!pipe)return std::nullopt;std::string out;char buffer[8192];while(std::fgets(buffer,sizeof(buffer),pipe))out+=buffer;const int status=pclose(pipe);if(status==-1||!WIFEXITED(status)||WEXITSTATUS(status)!=0)return std::nullopt;return out;}
std::string url(std::string base,const std::string& doc,const std::string& tail={}){while(!base.empty()&&base.back()=='/')base.pop_back();return base+"/"+upper(doc)+"/DADOS/"+tail;}
std::optional<BalanceRemoteMetadata> head(const std::string& doc,int year,const std::string& base){const auto target=url(base,doc,lower(doc)+"_cia_aberta_"+std::to_string(year)+".zip");const auto result=capture("curl --fail --silent --show-error --head --location --max-time 60 "+quote(target)+" 2>/dev/null");if(!result)return std::nullopt;std::istringstream lines(*result);std::string line;long long size=-1;BalanceRemoteMetadata meta;while(std::getline(lines,line)){line=trim(line);const auto colon=line.find(':');if(colon==std::string::npos)continue;auto key=lower(line.substr(0,colon));auto value=trim(line.substr(colon+1));if(key=="content-length"){try{size=std::stoll(value);}catch(...){}}else if(key=="etag")meta.etag=value;else if(key=="last-modified")meta.last_modified=value;}if(size>=0)meta.zip_bytes=size;return meta;}
Json load_manifest(const std::filesystem::path& path){if(!std::filesystem::exists(path))return Json::object();try{std::ifstream in(path);Json value;in>>value;return value.is_object()?value:Json::object();}catch(...){return Json::object();}}
void save_manifest(const std::filesystem::path& path,const Json& manifest){auto tmp=path;tmp+=".tmp";{std::ofstream out(tmp,std::ios::binary|std::ios::trunc);if(!out)throw std::runtime_error("cannot write CVM balance manifest");out<<manifest.dump(2)<<'\n';out.flush();if(!out)throw std::runtime_error("cannot flush CVM balance manifest");}std::error_code ec;std::filesystem::rename(tmp,path,ec);if(ec){std::filesystem::remove(path);std::filesystem::rename(tmp,path);}}
BalanceManifestMap manifest_sizes(const Json& manifest){BalanceManifestMap result;if(!manifest.is_object())return result;for(auto doc=manifest.begin();doc!=manifest.end();++doc){if(!doc.value().is_object())continue;for(auto year=doc.value().begin();year!=doc.value().end();++year){try{const int y=std::stoi(year.key());const auto bytes=year.value().find("zip_bytes");if(bytes!=year.value().end()&&bytes->is_number_integer())result[doc.key()][y]=bytes->get<long long>();}catch(...){}}}return result;}
std::string iso_file_time(const std::filesystem::path& path){const auto file_time=std::filesystem::last_write_time(path);const auto system_time=std::chrono::time_point_cast<std::chrono::system_clock::duration>(file_time-std::filesystem::file_time_type::clock::now()+std::chrono::system_clock::now());const auto stamp=std::chrono::system_clock::to_time_t(system_time);std::tm tm{};localtime_r(&stamp,&tm);char out[32];std::strftime(out,sizeof(out),"%Y-%m-%dT%H:%M:%S",&tm);return out;}
void add_meta(Json& entry,const std::optional<BalanceRemoteMetadata>& meta){if(!meta)return;if(meta->zip_bytes)entry["zip_bytes"]=*meta->zip_bytes;if(!meta->etag.empty())entry["etag"]=meta->etag;if(!meta->last_modified.empty())entry["last_modified"]=meta->last_modified;}
std::optional<BalanceRemoteMetadata> find_meta(const BalanceRemoteMap& remote,const std::string& doc,int year){const auto d=remote.find(doc);if(d==remote.end())return std::nullopt;const auto y=d->second.find(year);return y==d->second.end()?std::nullopt:y->second;}
}

std::vector<int> list_balance_years(const std::string& doc,const std::string& base,int current_year){
  const auto listing=capture("curl --fail --silent --show-error --location --max-time 60 "+quote(url(base,doc))+" 2>/dev/null");
  std::vector<int> years;
  if(listing){const std::regex pattern(lower(doc)+"_cia_aberta_([0-9]{4})\\.zip",std::regex::icase);for(std::sregex_iterator it(listing->begin(),listing->end(),pattern),end;it!=end;++it)years.push_back(std::stoi((*it)[1].str()));std::sort(years.begin(),years.end());years.erase(std::unique(years.begin(),years.end()),years.end());}
  if(!years.empty())return years;
  const int first=upper(doc)=="DFP"?2010:2011;
  for(int year=first;year<=current_year;++year)years.push_back(year);
  return years;
}

BalanceCollectorResult run_balance_collector(const BalanceCollectorOptions& options,const std::string& base){
  if(options.destination_root.empty())throw std::invalid_argument("destination_root is required");
  for(const auto& doc:options.docs)if(upper(doc)!="DFP"&&upper(doc)!="ITR")throw std::invalid_argument("doc must be DFP or ITR");
  if(options.refresh_years<0)throw std::invalid_argument("refresh_years must not be negative");
  const int current=options.current_year?options.current_year:[](){std::time_t t=std::time(nullptr);std::tm tm{};localtime_r(&t,&tm);return tm.tm_year+1900;}();
  std::filesystem::create_directories(options.destination_root);
  std::map<std::string,std::vector<int>> years;BalanceRemoteMap remote;
  for(const auto& raw:options.docs){const auto doc=upper(raw);years[doc]=list_balance_years(doc,base,current);for(int year:years[doc])remote[doc][year]=head(doc,year,base);}
  const auto manifest_path=options.destination_root/"_manifest.json";Json manifest=load_manifest(manifest_path);
  auto rows=plan_balance_downloads(options.docs,years,options.destination_root,options.start_year,options.end_year,
      options.statements,options.scopes,remote,manifest_sizes(manifest),current,options.refresh_years,options.full_mode);
  BalanceCollectorResult result{rows,0};if(options.dry_run)return result;
  for(const auto& row:rows){auto& doc_manifest=manifest[row.doc];if(!doc_manifest.is_object())doc_manifest=Json::object();const auto meta=find_meta(remote,row.doc,row.year);
    if(row.decision=="adopt"){
      const auto dir=options.destination_root/row.doc;std::vector<std::string> members;const auto suffix="_"+std::to_string(row.year)+".csv";
      for(const auto& entry:std::filesystem::directory_iterator(dir))if(entry.is_regular_file()&&entry.path().filename().string().size()>=suffix.size()&&entry.path().filename().string().substr(entry.path().filename().string().size()-suffix.size())==suffix)members.push_back(entry.path().filename().string());
      std::sort(members.begin(),members.end());Json saved=Json::object();add_meta(saved,meta);saved["downloaded_at"]=iso_file_time(dir/balance_index_name(row.doc,row.year));saved["members"]=members;saved["diff"]="adotado do disco";doc_manifest[std::to_string(row.year)]=std::move(saved);save_manifest(manifest_path,manifest);continue;
    }
    if(!row.download)continue;
    const auto target_url=url(base,row.doc,lower(row.doc)+"_cia_aberta_"+std::to_string(row.year)+".zip");
    auto downloaded=download_balance_archive(target_url,row.doc,row.year,options.statements,options.scopes,options.destination_root/row.doc);
    if(!downloaded)continue;
    Json saved=Json::object();add_meta(saved,meta);saved["zip_bytes"]=downloaded->zip_bytes;if(!downloaded->etag.empty())saved["etag"]=downloaded->etag;if(!downloaded->last_modified.empty())saved["last_modified"]=downloaded->last_modified;saved["downloaded_at"]=downloaded->downloaded_at;saved["members"]=downloaded->members;saved["diff"]=downloaded->diff;doc_manifest[std::to_string(row.year)]=std::move(saved);save_manifest(manifest_path,manifest);++result.downloaded;
  }
  return result;
}
}
