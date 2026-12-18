#include "cvm_balance_collector_archive.hpp"

#include "csv.hpp"

#include <algorithm>
#include <cstdio>
#include <ctime>
#include <fstream>
#include <set>
#include <sstream>
#include <stdexcept>
#include <sys/wait.h>

namespace tradeswift::cvm {
namespace {
using Key=std::tuple<std::string,std::string,std::string>;
using Index=std::map<Key,std::string>;
std::string quote(const std::string& text){std::string result="'";for(char c:text){if(c=='\'')result+="'\\''";else result+=c;}return result+'\'';}
std::string basename(std::string text){std::replace(text.begin(),text.end(),'\\','/');const auto pos=text.find_last_of('/');return pos==std::string::npos?text:text.substr(pos+1);}
std::string latin1_utf8(const std::string& text){std::string out;for(unsigned char c:text){if(c<128)out.push_back(static_cast<char>(c));else{out.push_back(static_cast<char>(0xc0|(c>>6)));out.push_back(static_cast<char>(0x80|(c&63)));}}return out;}
std::vector<std::string> names(const std::filesystem::path& zip){FILE* pipe=popen(("unzip -Z1 "+quote(zip.string())).c_str(),"r");if(!pipe)throw std::runtime_error("could not start unzip");std::vector<std::string> result;char buffer[4096];while(std::fgets(buffer,sizeof(buffer),pipe)){std::string value(buffer);while(!value.empty()&&(value.back()=='\n'||value.back()=='\r'))value.pop_back();result.push_back(std::move(value));}const int status=pclose(pipe);if(status==-1||!WIFEXITED(status)||WEXITSTATUS(status)!=0)throw std::runtime_error("could not list DFP/ITR ZIP members");return result;}
bool extract(const std::filesystem::path& zip,const std::string& member,const std::filesystem::path& target){auto tmp=target;tmp+=".tmp";const auto command="unzip -p "+quote(zip.string())+" "+quote(member)+" > "+quote(tmp.string());const int status=std::system(command.c_str());if(status==-1||!WIFEXITED(status)||WEXITSTATUS(status)!=0){std::filesystem::remove(tmp);throw std::runtime_error("failed to extract CVM archive member "+member);}std::error_code error;std::filesystem::rename(tmp,target,error);if(error){std::filesystem::remove(target);std::filesystem::rename(tmp,target);}return true;}
Index read_index(const std::filesystem::path& path){std::ifstream file(path,std::ios::binary);if(!file)return {};std::string content((std::istreambuf_iterator<char>(file)),{});auto records=tradeswift::parse_delimited(content,';');if(records.empty())return {};std::map<std::string,std::size_t> columns;for(std::size_t i=0;i<records.front().size();++i)columns[latin1_utf8(records.front()[i])]=i;auto get=[&](const std::vector<std::string>& row,const std::string& col){auto it=columns.find(col);return it==columns.end()||it->second>=row.size()?std::string{}:latin1_utf8(row[it->second]);};Index result;for(std::size_t i=1;i<records.size();++i)result[{get(records[i],"CNPJ_CIA"),get(records[i],"DT_REFER"),get(records[i],"VERSAO")}]=get(records[i],"DENOM_CIA");return result;}
std::string now_local(){const auto now=std::time(nullptr);std::tm local{};localtime_r(&now,&local);char buffer[32];std::strftime(buffer,sizeof(buffer),"%Y-%m-%dT%H:%M:%S",&local);return buffer;}
}
std::string balance_index_diff(const Index& old_index,const Index& new_index){std::set<std::string> old_cnpjs;for(const auto& item:old_index)old_cnpjs.insert(std::get<0>(item.first));std::set<Key> new_keys;for(const auto& item:new_index)if(old_index.find(item.first)==old_index.end())new_keys.insert(item.first);std::set<std::string> new_companies;for(const auto& item:new_index)if(!old_cnpjs.count(std::get<0>(item.first)))new_companies.insert(item.second);
  if(old_index.empty()){std::set<std::string> companies;for(const auto& item:new_index)companies.insert(std::get<0>(item.first));return std::to_string(companies.size())+" empresas, "+std::to_string(new_index.size())+" documentos";}
  if(new_keys.empty())return "sem documentos novos no indice";
  std::string result="+"+std::to_string(new_keys.size())+" documento(s) novo(s)/reapresentado(s)";
  if(!new_companies.empty()){std::string shown;std::size_t i=0;for(const auto& name:new_companies){if(i==5)break;if(!shown.empty())shown+=", ";shown+=name;++i;}if(new_companies.size()>5)shown+=" ...";result+=", +"+std::to_string(new_companies.size())+" empresa(s) nova(s): "+shown;}
  return result;
}
std::optional<BalanceDownloadEntry> download_balance_archive(const std::string& url,const std::string& doc,int year,const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes,const std::filesystem::path& out){
  std::filesystem::create_directories(out);auto zip=out/(doc+"_cia_aberta_"+std::to_string(year)+".zip.tmp");auto headers=out/(doc+"_cia_aberta_"+std::to_string(year)+".headers.tmp");
  try {const auto command="curl --fail --silent --show-error --location --max-time 180 --dump-header "+quote(headers.string())+" --output "+quote(zip.string())+" "+quote(url);const int status=std::system(command.c_str());if(status==-1||!WIFEXITED(status)||WEXITSTATUS(status)!=0){std::filesystem::remove(zip);std::filesystem::remove(headers);return std::nullopt;}
    std::string etag,modified;std::ifstream header_file(headers);std::string line;while(std::getline(header_file,line)){if(!line.empty()&&line.back()=='\r')line.pop_back();const auto colon=line.find(':');if(colon==std::string::npos)continue;std::string key=line.substr(0,colon),value=line.substr(colon+1);while(!value.empty()&&(value.front()==' '||value.front()=='\t'))value.erase(value.begin());std::transform(key.begin(),key.end(),key.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));});if(key=="etag")etag=value;else if(key=="last-modified")modified=value;}
    auto result=extract_wanted_balance_archive(zip,doc,year,statements,scopes,out,std::nullopt,etag,modified);std::filesystem::remove(zip);std::filesystem::remove(headers);return result;}
  catch(...){std::filesystem::remove(zip);std::filesystem::remove(headers);throw;}
}
std::optional<BalanceDownloadEntry> extract_wanted_balance_archive(const std::filesystem::path& zip,const std::string& doc,int year,const std::optional<std::vector<std::string>>& statements,const std::vector<std::string>& scopes,const std::filesystem::path& out,std::optional<long long> bytes,const std::string& etag,const std::string& modified){
  std::filesystem::create_directories(out);const auto index_path=out/balance_index_name(doc,year);const auto old_index=read_index(index_path);std::vector<std::string> selected;Index new_index;
  for(const auto& member:names(zip)){if(!balance_wanted_member(member,doc,year,statements,scopes))continue;const auto name=basename(member);extract(zip,member,out/name);selected.push_back(name);if(name==balance_index_name(doc,year))new_index=read_index(out/name);}
  if(selected.empty())return std::nullopt;
  std::sort(selected.begin(),selected.end());std::error_code ec;const auto size=bytes.value_or(static_cast<long long>(std::filesystem::file_size(zip,ec)));if(ec)throw std::runtime_error("could not determine CVM archive size");
  return BalanceDownloadEntry{size,etag,modified,now_local(),balance_index_diff(old_index,new_index),std::move(selected)};
}
}
