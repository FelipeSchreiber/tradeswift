#include "cvm_statement_files.hpp"

#include "csv.hpp"
#include <algorithm>
#include <cctype>
#include <fstream>
#include <iomanip>
#include <map>
#include <regex>
#include <sstream>
#include <stdexcept>

namespace tradeswift::cvm {
namespace {
struct Source { std::filesystem::path path; std::string statement,scope; };
std::string latin1_to_utf8(const std::string& text){
  std::string out;for(unsigned char c:text){if(c<0x80)out.push_back(static_cast<char>(c));else{out.push_back(static_cast<char>(0xc0|(c>>6)));out.push_back(static_cast<char>(0x80|(c&0x3f)));}}return out;
}
std::string normalize_date(std::string text){
  if(text.size()==10&&text[2]=='/'&&text[5]=='/')return text.substr(6,4)+"-"+text.substr(3,2)+"-"+text.substr(0,2);
  return text;
}
std::vector<Source> discover(const std::filesystem::path& root,const std::regex& pattern){
  if(!std::filesystem::is_directory(root))throw std::runtime_error("CVM raw directory does not exist: "+root.string());
  std::vector<Source> found;
  for(const std::string doc:{"DFP","ITR"}){
    const auto dir=root/doc;if(!std::filesystem::is_directory(dir))continue;
    std::vector<std::filesystem::path> paths;for(const auto& entry:std::filesystem::directory_iterator(dir))if(entry.is_regular_file())paths.push_back(entry.path());
    std::sort(paths.begin(),paths.end());
    for(const auto& path:paths){std::smatch match;const auto name=path.filename().string();if(std::regex_search(name,match,pattern)){
      std::string statement=match[1].str(),scope=match[2].str();
      std::transform(statement.begin(),statement.end(),statement.begin(),[](unsigned char c){return static_cast<char>(std::toupper(c));});
      std::transform(scope.begin(),scope.end(),scope.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));});
      found.push_back({path,statement,scope});
    }}
  }
  if(found.empty())throw std::runtime_error("No matching CVM statement CSV files under "+root.string());
  return found;
}
std::string required(const std::vector<std::string>& row,const std::map<std::string,std::size_t>& columns,const std::string& name){
  const auto it=columns.find(name);if(it==columns.end())throw std::runtime_error("Required CVM CSV column missing: "+name);
  return it->second<row.size()?row[it->second]:"";
}
std::vector<std::pair<std::map<std::string,std::size_t>,std::vector<std::vector<std::string>>>> read_sources(const std::vector<Source>& sources){
  std::vector<std::pair<std::map<std::string,std::size_t>,std::vector<std::vector<std::string>>>> result;
  for(const auto& source:sources){std::ifstream file(source.path,std::ios::binary);if(!file)throw std::runtime_error("Could not open CVM CSV: "+source.path.string());
    std::ostringstream buffer;buffer<<file.rdbuf();auto records=tradeswift::parse_delimited(buffer.str(),';');if(records.empty())continue;
    std::map<std::string,std::size_t> header;for(std::size_t i=0;i<records.front().size();++i){auto name=latin1_to_utf8(records.front()[i]);if(i==0&&name.rfind("\xef\xbb\xbf",0)==0)name.erase(0,3);header[name]=i;}
    records.erase(records.begin());for(auto& row:records)for(auto& field:row)field=latin1_to_utf8(field);
    result.push_back({std::move(header),std::move(records)});
  }
  return result;
}
std::string escape(const std::string& value){if(value.find_first_of(",\"\r\n")==std::string::npos)return value;std::string out="\"";for(char c:value){if(c=='"')out+='"';out+=c;}return out+'"';}
template<class Rows>void write_csv(const std::filesystem::path& path,const std::vector<std::string>& header,const Rows& rows){
  std::ofstream file(path,std::ios::binary);if(!file)throw std::runtime_error("Could not write CSV: "+path.string());
  auto write=[&](const auto& values){for(std::size_t i=0;i<values.size();++i){if(i)file<<',';file<<escape(values[i]);}file<<'\n';};write(header);for(const auto& row:rows)write(row);
}
std::string number(double value){std::ostringstream out;out<<std::setprecision(17)<<value;return out.str();}
}

std::vector<BalanceRow> load_balance_sheets(const std::filesystem::path& root){
  const auto sources=discover(root,std::regex("_(BPA|BPP)_(con|ind)_([0-9]{4})\\.csv$",std::regex::icase));
  std::vector<BalanceInput> input;
  for(const auto& source:sources){auto files=read_sources({source});if(files.empty())continue;const auto& file=files.front();const auto& columns=file.first;
    for(const auto& row:file.second)input.push_back({required(row,columns,"CNPJ_CIA"),normalize_date(required(row,columns,"DT_REFER")),
      required(row,columns,"VERSAO"),required(row,columns,"DENOM_CIA"),required(row,columns,"CD_CVM"),required(row,columns,"ESCALA_MOEDA"),
      required(row,columns,"ORDEM_EXERC"),normalize_date(required(row,columns,"DT_FIM_EXERC")),required(row,columns,"CD_CONTA"),
      required(row,columns,"DS_CONTA"),required(row,columns,"VL_CONTA"),required(row,columns,"ST_CONTA_FIXA"),
      source.statement=="BPA"?"ativo":"passivo",source.scope});
  }
  return build_balance_sheet(input);
}
std::vector<IncomeRow> load_income_statements(const std::filesystem::path& root){
  const auto sources=discover(root,std::regex("_(DRE|DVA)_(con|ind)_([0-9]{4})\\.csv$",std::regex::icase));
  std::vector<IncomeInput> input;
  for(const auto& source:sources){auto files=read_sources({source});if(files.empty())continue;const auto& file=files.front();const auto& columns=file.first;
    for(const auto& row:file.second)input.push_back({required(row,columns,"CNPJ_CIA"),normalize_date(required(row,columns,"DT_REFER")),
      required(row,columns,"VERSAO"),required(row,columns,"DENOM_CIA"),required(row,columns,"CD_CVM"),required(row,columns,"ESCALA_MOEDA"),
      required(row,columns,"ORDEM_EXERC"),normalize_date(required(row,columns,"DT_INI_EXERC")),normalize_date(required(row,columns,"DT_FIM_EXERC")),
      required(row,columns,"CD_CONTA"),required(row,columns,"DS_CONTA"),required(row,columns,"VL_CONTA"),source.statement,source.scope});
  }
  return build_income_statement(input);
}
void write_balance_sheets(const std::filesystem::path& dir,const std::vector<BalanceRow>& rows){
  std::filesystem::create_directories(dir);std::vector<std::vector<std::string>> output;
  for(const auto& r:rows)output.push_back({r.cnpj,r.cvm_code,r.company_name,r.scope,r.side,r.end_date,r.quarter,r.account_code,r.account_description,std::to_string(r.level),r.equity?"True":"False",number(r.value)});
  write_csv(dir/"bp_timeseries.csv",{"cnpj","cd_cvm","denom_cia","scope","side","dt_fim_exerc","quarter","cd_conta","ds_conta","level","is_pl","vl_reais"},output);
  const auto companies=balance_sheet_companies_index(rows);output.clear();
  for(const auto& r:companies)output.push_back({r.cvm_code,r.cnpj,r.company_name,std::to_string(r.period_count),r.first_period,r.last_period,r.scopes});
  write_csv(dir/"bp_companies.csv",{"cd_cvm","cnpj","denom_cia","n_periodos","primeiro","ultimo","scopes"},output);
}
void write_income_statements(const std::filesystem::path& dir,const std::vector<IncomeRow>& rows){
  std::filesystem::create_directories(dir);std::vector<std::vector<std::string>> output;
  for(const auto& r:rows)output.push_back({r.cnpj,r.cvm_code,r.company_name,r.scope,r.start_date,r.end_date,r.quarter,r.item,r.account_code,r.account_description,number(r.ytd),r.has_ltm?number(r.ltm):""});
  write_csv(dir/"dre_timeseries.csv",{"cnpj","cd_cvm","denom_cia","scope","dt_ini_exerc","dt_fim_exerc","quarter","item","cd_conta","ds_conta","ytd","ltm"},output);
}
}
