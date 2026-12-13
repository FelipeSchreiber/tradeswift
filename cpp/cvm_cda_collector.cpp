#include "cvm_cda_collector.hpp"

#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <stdexcept>
#include <sys/wait.h>

namespace tradeswift::cvm {
namespace {
std::string shell_quote(const std::string& value){
  std::string out="'";for(char c:value){if(c=='\'')out+="'\\''";else out+=c;}out+='\'';return out;
}
bool run(const std::string& command){const int status=std::system(command.c_str());return status!=-1&&WIFEXITED(status)&&WEXITSTATUS(status)==0;}
std::vector<std::string> zip_members(const std::filesystem::path& path){
  const std::string command="unzip -Z1 "+shell_quote(path.string());FILE* pipe=popen(command.c_str(),"r");
  if(!pipe)throw std::runtime_error("could not start unzip to list CDA archive");
  std::vector<std::string> names;char buffer[4096];while(std::fgets(buffer,sizeof(buffer),pipe)){std::string name(buffer);while(!name.empty()&&(name.back()=='\n'||name.back()=='\r'))name.pop_back();names.push_back(std::move(name));}
  const int status=pclose(pipe);if(status==-1||!WIFEXITED(status)||WEXITSTATUS(status)!=0)throw std::runtime_error("could not read CDA zip member list");return names;
}
}

std::vector<CdaArchiveJob> plan_cda_archives(const std::filesystem::path& dir,int cutoff_year,int cutoff_month){
  if(cutoff_month<1||cutoff_month>12)throw std::invalid_argument("cutoff month must be 1..12");
  std::vector<CdaArchiveJob> jobs;
  for(int year=2005;year<=2022;++year)jobs.push_back({"https://dados.cvm.gov.br/dados/FI/DOC/CDA/DADOS/HIST/cda_fi_"+std::to_string(year)+".zip",dir/("cda_fi_BLC_2_"+std::to_string(year)+".csv")});
  for(int year=2023;year<=cutoff_year;++year){const int last=year==cutoff_year?cutoff_month:12;for(int month=1;month<=last;++month){char suffix[3]{static_cast<char>('0'+month/10),static_cast<char>('0'+month%10),'\0'};jobs.push_back({"https://dados.cvm.gov.br/dados/FI/DOC/CDA/DADOS/cda_fi_"+std::to_string(year)+suffix+".zip",dir/("cda_fi_BLC_2_"+std::to_string(year)+suffix+".csv")});}}
  return jobs;
}

bool extract_cda_block(const std::filesystem::path& zip_path,const std::string& block,const std::filesystem::path& destination){
  std::string selected;for(const auto& name:zip_members(zip_path))if(name.find(block)!=std::string::npos){selected=name;break;}
  if(selected.empty())return false;
  const auto parent=destination.parent_path();if(!parent.empty())std::filesystem::create_directories(parent);
  auto temporary=destination;temporary+=".part";
  const std::string command="unzip -p "+shell_quote(zip_path.string())+" "+shell_quote(selected)+" > "+shell_quote(temporary.string());
  if(!run(command)){std::filesystem::remove(temporary);throw std::runtime_error("failed extracting CDA block "+selected);}
  std::error_code error;std::filesystem::rename(temporary,destination,error);
  if(error){std::filesystem::remove(destination);std::filesystem::rename(temporary,destination);}
  return true;
}

bool download_and_extract_cda(const std::string& url,const std::filesystem::path& destination){
  if(std::filesystem::exists(destination))return true;
  const auto parent=destination.parent_path();if(!parent.empty())std::filesystem::create_directories(parent);
  auto zip=destination;zip+=".zip.tmp";
  const std::string command="curl --fail --silent --show-error --location --max-time 180 --output "+shell_quote(zip.string())+" "+shell_quote(url);
  if(!run(command)){std::filesystem::remove(zip);return false;}
  try {const bool found=extract_cda_block(zip,"BLC_2",destination);std::filesystem::remove(zip);return found;}
  catch(...){std::filesystem::remove(zip);throw;}
}

std::vector<bool> download_all_cda(const std::filesystem::path& dir,int cutoff_year,int cutoff_month){
  std::filesystem::create_directories(dir);std::vector<bool> results;
  for(const auto& job:plan_cda_archives(dir,cutoff_year,cutoff_month))results.push_back(download_and_extract_cda(job.url,job.destination));
  return results;
}
}
