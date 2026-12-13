#include "cvm_open_fund_data_files.hpp"

#include "csv.hpp"

#include <algorithm>
#include <cctype>
#include <fstream>
#include <set>
#include <stdexcept>

namespace tradeswift::cvm {
namespace {
std::string latin1_to_utf8(const std::string& value){std::string result;for(unsigned char c:value){if(c<0x80)result.push_back(static_cast<char>(c));else{result.push_back(static_cast<char>(0xc0|(c>>6)));result.push_back(static_cast<char>(0x80|(c&0x3f)));}}return result;}
bool missing(const std::optional<std::string>& value){if(!value||value->empty())return true;std::string lowered=*value;std::transform(lowered.begin(),lowered.end(),lowered.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));});return lowered=="nan"||lowered=="na"||lowered=="n/a"||lowered=="null"||lowered=="none";}
bool supported_filename(const std::string& name){for(int year=2020;year<=2025;++year)if(name.find(std::to_string(year))!=std::string::npos)return true;return false;}
std::string escape_csv(const std::string& value){if(value.find_first_of(",\"\r\n")==std::string::npos)return value;std::string result="\"";for(char c:value){if(c=='"')result+='"';result+=c;}return result+'"';}
}
OpenFundDataset gather_open_fund_data(const std::filesystem::path& dir){
  if(!std::filesystem::is_directory(dir))throw std::runtime_error("CVM extracted-file directory does not exist: "+dir.string());
  std::vector<std::filesystem::path> paths;for(const auto& entry:std::filesystem::directory_iterator(dir))if(entry.is_regular_file()&&entry.path().extension()==".csv"&&supported_filename(entry.path().filename().string()))paths.push_back(entry.path());
  std::sort(paths.begin(),paths.end());OpenFundDataset result;std::set<std::string> known_columns;
  for(const auto& path:paths){std::ifstream file(path,std::ios::binary);if(!file)throw std::runtime_error("could not read CVM CSV: "+path.string());std::string content((std::istreambuf_iterator<char>(file)),{});auto records=tradeswift::parse_delimited(content,';');if(records.empty())continue;
    std::vector<std::string> columns;for(const auto& name:records.front()){auto decoded=latin1_to_utf8(name);if(decoded.rfind("\xef\xbb\xbf",0)==0)decoded.erase(0,3);columns.push_back(decoded);if(known_columns.insert(decoded).second)result.columns.push_back(decoded);}
    for(std::size_t i=1;i<records.size();++i){std::map<std::string,std::optional<std::string>> row;for(std::size_t j=0;j<columns.size();++j)row[columns[j]]=j<records[i].size()?std::optional<std::string>(latin1_to_utf8(records[i][j])):std::nullopt;result.rows.push_back(std::move(row));}
  }
  for(auto& row:result.rows)for(const auto& column:result.columns)row.try_emplace(column,std::nullopt);
  if(std::find(result.columns.begin(),result.columns.end(),"CNPJ_FUNDO")==result.columns.end()||std::find(result.columns.begin(),result.columns.end(),"CNPJ_FUNDO_CLASSE")==result.columns.end())throw std::runtime_error("CVM open-fund CSVs must contain CNPJ_FUNDO and CNPJ_FUNDO_CLASSE");
  for(auto& row:result.rows){auto& fund=row["CNPJ_FUNDO"];const auto& share=row["CNPJ_FUNDO_CLASSE"];if(missing(fund)&&!missing(share))fund=share;}
  return result;
}
void write_open_fund_data(const std::filesystem::path& destination,const OpenFundDataset& dataset){
  if(!destination.parent_path().empty())std::filesystem::create_directories(destination.parent_path());
  std::ofstream file(destination,std::ios::binary);
  if(!file)throw std::runtime_error("could not write combined CVM file: "+destination.string());
  auto row_out=[&](const std::vector<std::string>& values){for(std::size_t i=0;i<values.size();++i){if(i)file<<',';file<<escape_csv(values[i]);}file<<'\n';};row_out(dataset.columns);
  for(const auto& row:dataset.rows){std::vector<std::string> values;for(const auto& column:dataset.columns){const auto found=row.find(column);values.push_back(found==row.end()||!found->second?"":*found->second);}row_out(values);}
}
}
