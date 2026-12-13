#include "cvm_fca_collector.hpp"

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <set>
#include <stdexcept>
#include <sys/wait.h>
#include <vector>

namespace tradeswift::cvm {
namespace {
std::string shell_quote(const std::string& value){std::string out="'";for(char c:value){if(c=='\'')out+="'\\''";else out+=c;}return out+'\'';}
bool command_ok(const std::string& command){const int status=std::system(command.c_str());return status!=-1&&WIFEXITED(status)&&WEXITSTATUS(status)==0;}
std::vector<std::string> list_members(const std::filesystem::path& zip){
  FILE* pipe=popen(("unzip -Z1 "+shell_quote(zip.string())).c_str(),"r");if(!pipe)throw std::runtime_error("could not start unzip");
  std::vector<std::string> result;char buffer[4096];while(std::fgets(buffer,sizeof(buffer),pipe)){std::string name(buffer);while(!name.empty()&&(name.back()=='\n'||name.back()=='\r'))name.pop_back();result.push_back(std::move(name));}
  const int status=pclose(pipe);if(status==-1||!WIFEXITED(status)||WEXITSTATUS(status)!=0)throw std::runtime_error("could not list FCA archive");return result;
}
std::string basename(std::string name){std::replace(name.begin(),name.end(),'\\','/');const auto at=name.find_last_of('/');return at==std::string::npos?name:name.substr(at+1);}
bool extract_one(const std::filesystem::path& zip,const std::string& member,const std::filesystem::path& target){
  std::filesystem::create_directories(target.parent_path());auto temp=target;temp+=".tmp";
  if(!command_ok("unzip -p "+shell_quote(zip.string())+" "+shell_quote(member)+" > "+shell_quote(temp.string()))){std::filesystem::remove(temp);throw std::runtime_error("failed extracting FCA member "+member);}
  std::error_code error;std::filesystem::rename(temp,target,error);if(error){std::filesystem::remove(target);std::filesystem::rename(temp,target);}return true;
}
}
std::string fca_archive_url(int year){return "https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/FCA/DADOS/fca_cia_aberta_"+std::to_string(year)+".zip";}
std::vector<std::string> extract_fca_members(const std::filesystem::path& zip,int year,const std::filesystem::path& dir){
  std::filesystem::create_directories(dir);const std::set<std::string> wanted={"fca_cia_aberta_valor_mobiliario_"+std::to_string(year)+".csv","fca_cia_aberta_geral_"+std::to_string(year)+".csv"};
  std::vector<std::string> result;for(const auto& member:list_members(zip)){const auto name=basename(member);if(wanted.find(name)==wanted.end())continue;extract_one(zip,member,dir/name);result.push_back(name);}return result;
}
std::vector<std::string> download_fca_year_from(const std::string& url,int year,const std::filesystem::path& dir){
  std::filesystem::create_directories(dir);const auto zip=dir/("fca_cia_aberta_"+std::to_string(year)+".zip.tmp");
  if(!command_ok("curl --fail --silent --show-error --location --max-time 180 --output "+shell_quote(zip.string())+" "+shell_quote(url))){std::filesystem::remove(zip);return {};}
  try{auto result=extract_fca_members(zip,year,dir);std::filesystem::remove(zip);return result;}catch(...){std::filesystem::remove(zip);throw;}
}
std::vector<std::string> download_fca_year(int year,const std::filesystem::path& dir){return download_fca_year_from(fca_archive_url(year),year,dir);}
int download_fca(int years,int current_year,const std::filesystem::path& dir){if(years<0)throw std::invalid_argument("years must not be negative");int count=0;for(int year=current_year-years+1;year<=current_year;++year)if(!download_fca_year(year,dir).empty())++count;return count;}
}
