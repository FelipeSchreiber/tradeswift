#include "backtest_csv_files.hpp"

#include "csv.hpp"

#include <cmath>
#include <fstream>
#include <limits>
#include <map>
#include <stdexcept>

namespace tradeswift::backtest {
namespace {
struct CsvTable{std::map<std::string,std::size_t> columns;std::vector<std::vector<std::string>> rows;};
CsvTable read(const std::filesystem::path& path){std::ifstream file(path,std::ios::binary);if(!file)throw std::runtime_error("Could not open backtest CSV: "+path.string());const std::string content((std::istreambuf_iterator<char>(file)),{});auto records=tradeswift::parse_delimited(content,',');if(records.empty())throw std::runtime_error("Backtest CSV is empty: "+path.string());CsvTable table;for(std::size_t i=0;i<records.front().size();++i)table.columns[records.front()[i]]=i;records.erase(records.begin());table.rows=std::move(records);return table;}
std::size_t column(const CsvTable& table,const std::filesystem::path& path,const std::string& name){const auto it=table.columns.find(name);if(it==table.columns.end())throw std::runtime_error("Required CSV column '"+name+"' missing from "+path.string());return it->second;}
std::string cell(const std::vector<std::string>& row,std::size_t index){return index<row.size()?row[index]:std::string{};}
double number(const std::string& text){if(text.empty())return std::numeric_limits<double>::quiet_NaN();try{std::size_t used=0;const double value=std::stod(text,&used);if(used!=text.size())throw std::runtime_error("Invalid backtest number: "+text);return value;}catch(const std::invalid_argument&){throw std::runtime_error("Invalid backtest number: "+text);}catch(const std::out_of_range&){throw std::runtime_error("Invalid backtest number: "+text);}}
}
std::vector<BacktestPoint> run_csv(const std::filesystem::path& price_path,const std::filesystem::path& signal_path){
  const auto prices=read(price_path),signals=read(signal_path);const auto price_date=column(prices,price_path,"date"),price_close=column(prices,price_path,"C"),signal_date=column(signals,signal_path,"date"),signal_value=column(signals,signal_path,"signal");
  std::map<std::string,std::vector<double>> signal_by_date;for(const auto& row:signals.rows)signal_by_date[cell(row,signal_date)].push_back(number(cell(row,signal_value)));
  std::vector<JoinedPoint> joined;for(const auto& row:prices.rows){const auto date=cell(row,price_date);const auto match=signal_by_date.find(date);const double close=number(cell(row,price_close));if(match==signal_by_date.end()||match->second.empty())joined.push_back({date,close,false,0});else for(double signal:match->second)joined.push_back({date,close,true,signal});}
  return run_joined(joined);
}
void write_csv(const std::filesystem::path& output,const std::vector<BacktestPoint>& rows){if(!output.parent_path().empty())std::filesystem::create_directories(output.parent_path());std::ofstream file(output,std::ios::binary|std::ios::trunc);if(!file)throw std::runtime_error("Could not write backtest CSV: "+output.string());file<<"date,C,position,Market_Return,strategy_Return,cumulative_Return\n";for(const auto& row:rows)file<<row.date<<','<<row.close<<','<<row.position<<','<<row.market_return<<','<<row.strategy_return<<','<<row.cumulative_return<<'\n';}
}
