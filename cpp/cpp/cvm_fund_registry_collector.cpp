#include "cvm_fund_registry_collector.hpp"

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <stdexcept>
#include <sys/wait.h>
#include <vector>

namespace tradeswift::cvm {
namespace {
std::string quote(const std::string& value){std::string out="'";for(char c:value){if(c=='\'')out+="'\\''";else out+=c;}return out+'\'';}
bool command_ok(const std::string& command){const int status=std::system(command.c_str());return status!=-1&&WIFEXITED(status)&&WEXITSTATUS(status)==0;}
std::vector<std::string> members(const std::filesystem::path& zip){
  FILE* pipe=popen(("unzip -Z1 "+quote(zip.string())).c_str(),"r");if(!pipe)throw std::runtime_error("could not start unzip");
  std::vector<std::string> result;char buffer[4096];while(std::fgets(buffer,sizeof(buffer),pipe)){std::string value(buffer);while(!value.empty()&&(value.back()=='\n'||value.back()=='\r'))value.pop_back();result.push_back(std::move(value));}
  const int status=pclose(pipe);if(status==-1||!WIFEXITED(status)||WEXITSTATUS(status)!=0)throw std::runtime_error("could not list CVM registry zip");return result;
}
bool extract(const std::filesystem::path& zip,const std::string& member,const std::filesystem::path& target){
  std::filesystem::create_directories(target.parent_path());auto tmp=target;tmp+=".part";
  const auto cmd="unzip -p "+quote(zip.string())+" "+quote(member)+" > "+quote(tmp.string());
  if(!command_ok(cmd)){std::filesystem::remove(tmp);throw std::runtime_error("failed to extract CVM archive member: "+member);}
  std::error_code error;std::filesystem::rename(tmp,target,error);if(error){std::filesystem::remove(target);std::filesystem::rename(tmp,target);}return true;
}
std::filesystem::path safe_target(const std::filesystem::path& root,std::string member){
  std::replace(member.begin(),member.end(),'\\','/');std::filesystem::path rel(member);
  if(rel.is_absolute())throw std::runtime_error("archive member is absolute: "+member);
  const auto base=std::filesystem::absolute(root).lexically_normal();const auto target=(base/rel).lexically_normal();
  auto root_it=base.begin(),target_it=target.begin();for(;root_it!=base.end()&&target_it!=target.end()&&*root_it==*target_it;++root_it,++target_it){}
  if(root_it!=base.end())throw std::runtime_error("archive member escapes output directory: "+member);
  return target;
}
std::filesystem::path fetch(const std::string& url,const std::filesystem::path& zip){
  std::filesystem::create_directories(zip.parent_path());
  const std::string cmd="curl --fail --silent --show-error --location --max-time 180 --output "+quote(zip.string())+" "+quote(url);
  if(!command_ok(cmd)){std::filesystem::remove(zip);return {}; }return zip;
}
}

bool download_history_classes(const std::string& url,const std::filesystem::path& dir){
  std::filesystem::create_directories(dir);const auto zip=dir/"cad_fi_hist.zip.tmp";const auto downloaded=fetch(url,zip);if(downloaded.empty())return false;
  try{for(const auto& member:members(zip))if(member=="cad_fi_hist_classe.csv"){extract(zip,member,dir/member);std::filesystem::remove(zip);return true;}std::filesystem::remove(zip);return false;}
  catch(...){std::filesystem::remove(zip);throw;}
}
bool download_consolidated_registry(const std::string& url,const std::filesystem::path& dir){
  std::filesystem::create_directories(dir);const auto zip=dir/"registro_fundo_classe.zip.tmp";const auto downloaded=fetch(url,zip);if(downloaded.empty())return false;
  try{const auto root=std::filesystem::absolute(dir).lexically_normal();for(const auto& member:members(zip)){
      const auto target=safe_target(root,member);if(member.empty()||member.back()=='/'||member.back()=='\\'){std::filesystem::create_directories(target);continue;}extract(zip,member,target);
    }std::filesystem::remove(zip);return true;
  }catch(...){std::filesystem::remove(zip);throw;}
}
bool download_cvm_fund_history(const std::filesystem::path& dir){return download_history_classes("https://dados.cvm.gov.br/dados/FI/CAD/DADOS/cad_fi_hist.zip",dir);}
bool download_cvm_consolidated_registry(const std::filesystem::path& dir){return download_consolidated_registry("https://dados.cvm.gov.br/dados/FI/CAD/DADOS/registro_fundo_classe.zip",dir);}
}
