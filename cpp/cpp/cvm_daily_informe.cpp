#include "cvm_daily_informe.hpp"
#include "cvm_fund_registry_collector.hpp"
#include <algorithm>
#include <cctype>
#include <cstdio>
#include <ctime>
#include <fstream>
#include <iostream>
#include <map>
#include <optional>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace tradeswift::cvm {
namespace {
using Record=std::vector<std::string>;
bool read_record(std::istream& in,Record& fields,char delimiter=','){
  fields.clear();std::string field;bool quoted=false,consumed=false;char ch;
  while(in.get(ch)){consumed=true;if(quoted){if(ch=='"'){if(in.peek()=='"'){in.get(ch);field+='"';}else quoted=false;}else field+=ch;continue;}
    if(ch=='"'&&field.empty()){quoted=true;continue;}if(ch==delimiter){fields.push_back(std::move(field));field.clear();continue;}
    if(ch=='\n'){fields.push_back(std::move(field));return true;}if(ch=='\r')continue;field+=ch;
  }if(!consumed)return false;fields.push_back(std::move(field));return true;
}
std::string trim(std::string value){auto nonspace=[](unsigned char c){return !std::isspace(c);};value.erase(value.begin(),std::find_if(value.begin(),value.end(),nonspace));value.erase(std::find_if(value.rbegin(),value.rend(),nonspace).base(),value.end());return value;}
std::string latin1_utf8(const std::string& input){std::string out;out.reserve(input.size());for(unsigned char c:input){if(c<0x80)out+=static_cast<char>(c);else{out+=static_cast<char>(0xc0|(c>>6));out+=static_cast<char>(0x80|(c&0x3f));}}return out;}
std::string normalize_name(std::string value){value=latin1_utf8(value);if(value=="TP_FUNDO_CLASSE")return "TP_FUNDO";if(value=="CNPJ_FUNDO_CLASSE")return "CNPJ_FUNDO";return value;}
std::string csv_quote(const std::string& v){if(v.find_first_of(",\"\r\n")==std::string::npos)return v;std::string o="\"";for(char c:v){if(c=='"')o+='"';o+=c;}return o+'"';}
std::vector<std::string> read_header(const std::filesystem::path& path,char delimiter=',',bool latin1=false){std::ifstream in(path,std::ios::binary);if(!in)throw std::runtime_error("cannot read CSV: "+path.string());Record row;if(!read_record(in,row,delimiter))return {};for(auto& v:row)if(latin1)v=normalize_name(v);return row;}
std::optional<std::string> date_only(const std::string& raw){auto s=trim(raw);if(s.size()>=10&&s[4]=='-'&&s[7]=='-')return s.substr(0,10);return std::nullopt;}
std::optional<std::string> max_date(const std::filesystem::path& path){if(!std::filesystem::exists(path))return {};std::ifstream in(path,std::ios::binary);if(!in)throw std::runtime_error("cannot read combined CVM CSV");Record row;if(!read_record(in,row))return {};auto it=std::find(row.begin(),row.end(),"DT_COMPTC");if(it==row.end())throw std::invalid_argument("Combined CVM CSV is missing DT_COMPTC");auto index=static_cast<std::size_t>(it-row.begin());std::optional<std::string> result;while(read_record(in,row)){if(row.size()<=index)continue;auto d=date_only(row[index]);if(d&&(!result||*d>*result))result=*d;}return result;}
std::string today(){
  const auto now=std::time(nullptr);const auto* t=std::localtime(&now);
  if(!t)throw std::runtime_error("could not determine current date");
  const int year=t->tm_year+1900,month=t->tm_mon+1,day=t->tm_mday;
  auto pad=[](int value,int width){auto s=std::to_string(value);return std::string(static_cast<std::size_t>(std::max(0,width-static_cast<int>(s.size()))),'0')+s;};
  if(year<0||year>9999)throw std::runtime_error("current year is outside the supported range");
  return pad(year,4)+"-"+pad(month,2)+"-"+pad(day,2);
}
std::vector<std::pair<std::string,std::string>> plan(const std::optional<std::string>& since,const std::string& now,bool full){
  std::vector<std::pair<std::string,std::string>> out;
  auto add_months=[&](int y,int m,int ey,int em){
    while(y<ey||(y==ey&&m<=em)){
      if(m>12){m=1;++y;continue;}
      const auto month=m<10?"0"+std::to_string(m):std::to_string(m);
      const auto name="inf_diario_fi_"+std::to_string(y)+month+".zip";
      out.emplace_back("https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/"+name,name);
      ++m;
    }
  };
  if(full||!since){for(int year=2000;year<=2020;++year){auto name="inf_diario_fi_"+std::to_string(year)+".zip";out.emplace_back("https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/HIST/"+name,name);}add_months(2021,1,std::stoi(now.substr(0,4)),std::stoi(now.substr(5,2)));}
  else add_months(std::stoi(since->substr(0,4)),std::stoi(since->substr(5,2)),std::stoi(now.substr(0,4)),std::stoi(now.substr(5,2)));
  return out;
}
long long truncate_file(const std::filesystem::path& path,const std::string& cutoff,long long& dropped){
  if(!std::filesystem::exists(path))return 0;
  const auto temp=path.string()+".tmp";std::ifstream in(path,std::ios::binary);
  if(!in)throw std::runtime_error("cannot read combined CVM CSV");
  Record header;if(!read_record(in,header))return 0;
  auto it=std::find(header.begin(),header.end(),"DT_COMPTC");
  if(it==header.end())throw std::invalid_argument("Combined CVM CSV is missing DT_COMPTC");
  const auto date_col=static_cast<std::size_t>(it-header.begin());
  std::ofstream out(temp,std::ios::binary);if(!out)throw std::runtime_error("cannot create CVM truncate file");
  for(std::size_t i=0;i<header.size();++i){if(i)out<<',';out<<csv_quote(header[i]);}out<<'\n';
  long long kept=0;Record row;
  while(read_record(in,row)){
    if(row.size()<=date_col){++kept;for(std::size_t i=0;i<header.size();++i){if(i)out<<',';if(i<row.size())out<<csv_quote(row[i]);}out<<'\n';continue;}
    auto date=date_only(row[date_col]);if(date&&*date>cutoff){++dropped;continue;}
    for(std::size_t i=0;i<header.size();++i){if(i)out<<',';if(i<row.size())out<<csv_quote(row[i]);}out<<'\n';++kept;
  }
  out.close();if(!out)throw std::runtime_error("failed while writing truncated CVM CSV");std::filesystem::rename(temp,path);return kept;
}
std::vector<std::filesystem::path> input_files(const std::filesystem::path& dir,const std::filesystem::path& combined){std::vector<std::filesystem::path> files;for(const auto& entry:std::filesystem::directory_iterator(dir))if(entry.is_regular_file()&&entry.path().extension()==".csv"&&entry.path()!=combined)files.push_back(entry.path());return files;}
long long append_files(const std::filesystem::path& dir,const std::filesystem::path& combined,const std::optional<std::string>& since){
  const auto files=input_files(dir,combined);long long count=0;if(!files.empty()){
    const bool exists=std::filesystem::exists(combined);std::vector<std::string> columns;
    if(exists)columns=read_header(combined);
    else{std::map<std::string,bool> seen;for(const auto& file:files)for(const auto& name:read_header(file,';',true))if(!seen[name]){seen[name]=true;columns.push_back(name);}}
    std::ofstream out(combined,std::ios::binary|std::ios::app);if(!out)throw std::runtime_error("cannot append combined CVM CSV");
    if(!exists){for(std::size_t i=0;i<columns.size();++i){if(i)out<<',';out<<csv_quote(columns[i]);}out<<'\n';}
    for(const auto& file:files){std::ifstream in(file,std::ios::binary);if(!in)throw std::runtime_error("cannot read extracted CVM CSV: "+file.string());Record header;if(!read_record(in,header,';'))continue;for(auto& name:header)name=normalize_name(name);std::map<std::string,std::size_t> index;for(std::size_t i=0;i<header.size();++i)index.emplace(header[i],i);auto date=index.find("DT_COMPTC");Record row;
      while(read_record(in,row,';')){if(since&&date!=index.end()){if(row.size()<=date->second)continue;auto d=date_only(row[date->second]);if(!d||*d<=*since)continue;}for(std::size_t i=0;i<columns.size();++i){if(i)out<<',';auto c=index.find(columns[i]);if(c!=index.end()&&c->second<row.size())out<<csv_quote(latin1_utf8(row[c->second]));}out<<'\n';++count;}
    }out.close();if(!out)throw std::runtime_error("failed while appending combined CVM CSV");
    if(!exists&&count==0)std::filesystem::remove(combined);
  }
  for(const auto& entry:std::filesystem::directory_iterator(dir))
    if(entry.is_regular_file()&&entry.path()!=combined)std::filesystem::remove(entry.path());
  return count;
}
}

std::optional<std::string> daily_informe_last_date(const std::filesystem::path& combined) {
  return max_date(combined);
}

long long append_daily_informe_files(const std::filesystem::path& directory,
    const std::filesystem::path& combined,const std::optional<std::string>& since) {
  return append_files(directory,combined,since);
}

std::pair<long long,long long> truncate_daily_informe_after(const std::filesystem::path& combined,
    const std::string& cutoff) {
  long long dropped=0;
  const auto kept=truncate_file(combined,cutoff,dropped);
  return {kept,dropped};
}

DailyInformeResult run_daily_informe_collector(const std::filesystem::path& dir,bool full,const std::optional<std::string>& truncate_after){
  std::filesystem::create_directories(dir);const auto combined=dir/"combined_data.csv";
  if(truncate_after){long long dropped=0,kept=truncate_file(combined,*truncate_after,dropped);return {{},0,0,kept,dropped};}
  const auto since=full?std::optional<std::string>{}:max_date(combined);int downloads=0;
  for(const auto& [url,name]:plan(since,today(),full)){if(download_consolidated_registry(url,dir))++downloads;else std::cerr<<"WARN: failed to download "<<name<<'\n';}
  const auto appended=append_files(dir,combined,since);return {since,downloads,appended,0,0};
}
}
