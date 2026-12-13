#include "other_data.hpp"
#include "cvm_balance_collector.hpp"
#include "cvm_fca_collector.hpp"
#include "cvm_statement_files.hpp"
#include "ibov_ticker_map.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <algorithm>
#include <chrono>
#include <cstdlib>
#include <ctime>
#include <filesystem>
#include <fstream>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>
namespace tradeswift {
namespace {
using J=nlohmann::ordered_json;using namespace std::chrono;
struct Job{std::string state="idle",step,started_at,finished_at;int start_year=0,end_year=0,returncode=0,downloaded=0;bool has_returncode=false,has_downloaded=false;std::vector<std::string>log;};
Job job;std::mutex lock;
std::filesystem::path lake(){const char*p=std::getenv("TRADESWIFT_DATA_LAKE");return p&&*p?p:"data_lake";}
std::filesystem::path ibov(){const char*p=std::getenv("TRADESWIFT_IBOV_DIR");return p&&*p?p:lake()/"b3"/"ibov";}
std::filesystem::path overrides(){const char*p=std::getenv("TRADESWIFT_IBOV_OVERRIDES");return p&&*p?p:"data/processors/ibov/ticker_overrides.csv";}
int year_now(){std::time_t t=std::time(nullptr);std::tm tm{};localtime_r(&t,&tm);return tm.tm_year+1900;}
std::string now(){std::time_t t=std::time(nullptr);std::tm tm{};localtime_r(&t,&tm);char b[32];std::strftime(b,sizeof(b),"%Y-%m-%dT%H:%M:%S",&tm);return b;}
void log(const std::string&s){std::lock_guard<std::mutex>g(lock);if(job.log.size()==400)job.log.erase(job.log.begin());job.log.push_back(s);}
void set_step(const std::string&s){std::lock_guard<std::mutex>g(lock);job.step=s;if(job.log.size()==400)job.log.erase(job.log.begin());job.log.push_back("Etapa: "+s);}
std::string query_value(std::string_view q,const std::string&name){if(!q.empty()&&q.front()=='?')q.remove_prefix(1);while(!q.empty()){const auto amp=q.find('&');const auto part=q.substr(0,amp);const auto eq=part.find('=');if(part.substr(0,eq)==name)return eq==part.npos?"":std::string(part.substr(eq+1));if(amp==q.npos)break;q.remove_prefix(amp+1);}return {};}
J stats(const std::filesystem::path&p){long long count=0,bytes=0;std::error_code ec;if(std::filesystem::exists(p))for(auto&e:std::filesystem::directory_iterator(p,ec))if(e.is_regular_file()&&e.path().extension()==".csv"){++count;bytes+=static_cast<long long>(e.file_size());}return {{"files",count},{"bytes",bytes}};}
J free_bytes(){std::error_code ec;auto s=std::filesystem::space(".",ec);return ec?J(nullptr):J(s.available);}
J last_sync(const std::filesystem::path&p){std::ifstream f(p);if(!f)return nullptr;try{J root;f>>root;std::string latest;for(auto doc=root.begin();doc!=root.end();++doc)if(doc.value().is_object())for(auto year=doc.value().begin();year!=doc.value().end();++year){auto d=year.value().find("downloaded_at");if(d!=year.value().end()&&d->is_string()&&d->get<std::string>()>latest)latest=d->get<std::string>();}return latest.empty()?J(nullptr):J(latest);}catch(...){return nullptr;}}
void run_pull(int years){int rc=0,downloaded=0;auto raw=lake()/"cvm"/"balancos_cia_aberta";int end=year_now();try{set_step("coleta");cvm::BalanceCollectorOptions options;options.docs={"DFP","ITR"};options.destination_root=raw;options.start_year=end-years+1;options.end_year=end;options.statements=std::vector<std::string>{"BPA","BPP","DRE","DVA"};options.scopes={"con","ind"};options.current_year=end;options.refresh_years=2;auto result=cvm::run_balance_collector(options);downloaded=result.downloaded;{std::lock_guard<std::mutex>g(lock);job.downloaded=downloaded;job.has_downloaded=true;}
 if(downloaded>0){auto processed=raw/"processed";set_step("processamento");cvm::write_balance_sheets(processed,cvm::load_balance_sheets(raw));set_step("dre");cvm::write_income_statements(processed,cvm::load_income_statements(raw));set_step("fca");cvm::download_fca(2,end,lake()/"cvm"/"fca_cia_aberta");set_step("ticker_map");build_ibov_ticker_map(ibov(),lake()/"cvm"/"fca_cia_aberta",overrides());}else log("Nada novo baixado; reprocessamento pulado.");
 }catch(const std::exception&e){rc=1;log(std::string("ERRO: ")+e.what());}{std::lock_guard<std::mutex>g(lock);job.returncode=rc;job.has_returncode=true;job.state=rc==0?"done":"error";job.step.clear();job.finished_at=now();}}
J error_body(const std::string&type,const std::string&msg,int years){return J{{"detail",J::array({J{{"type",type},{"loc",{"body","years"}},{"msg",msg},{"input",years},{"ctx",{{type=="greater_than_equal"?"ge":"le",type=="greater_than_equal"?1:20}}}}})}};}
}
EvaluationResponse other_data_status_response(){J state;{std::lock_guard<std::mutex>g(lock);state={{"state",job.state},{"step",job.step.empty()?J(nullptr):J(job.step)},{"started_at",job.started_at.empty()?J(nullptr):J(job.started_at)},{"finished_at",job.finished_at.empty()?J(nullptr):J(job.finished_at)},{"start_year",job.start_year?J(job.start_year):J(nullptr)},{"end_year",job.end_year?J(job.end_year):J(nullptr)},{"returncode",job.has_returncode?J(job.returncode):J(nullptr)},{"downloaded",job.has_downloaded?J(job.downloaded):J(nullptr)},{"log",job.log.size()>80?std::vector<std::string>(job.log.end()-80,job.log.end()):job.log}};}auto raw=lake()/"cvm"/"balancos_cia_aberta";state["disk_free_bytes"]=free_bytes();state["last_sync"]=last_sync(raw/"_manifest.json");state["data_lake"]={{"DFP",stats(raw/"DFP")},{"ITR",stats(raw/"ITR")}};return {200,state.dump()};}
EvaluationResponse other_data_plan_response(std::string_view query){int years=5;auto text=query_value(query,"years");if(!text.empty())try{std::size_t used=0;years=std::stoi(text,&used);if(used!=text.size())throw std::invalid_argument("invalid");}catch(...){return {422,"{\"detail\":\"years must be an integer\"}"};}if(years<1||years>20)return {422,error_body(years<1?"greater_than_equal":"less_than_equal",years<1?"Input should be greater than or equal to 1":"Input should be less than or equal to 20",years).dump()};int end=year_now(),start=end-years+1;auto raw=lake()/"cvm"/"balancos_cia_aberta";try{cvm::BalanceCollectorOptions options;options.docs={"DFP","ITR"};options.destination_root=raw;options.start_year=start;options.end_year=end;options.statements=std::vector<std::string>{"BPA","BPP","DRE","DVA"};options.scopes={"con","ind"};options.current_year=end;options.refresh_years=2;options.dry_run=true;auto result=cvm::run_balance_collector(options);J rows=J::array();int todo=0;long long bytes=0;for(const auto&r:result.plan){rows.push_back({{"doc",r.doc},{"year",r.year},{"decision",r.decision},{"download",r.download},{"reason",r.reason},{"zip_bytes",r.zip_bytes?J(*r.zip_bytes):J(nullptr)}});if(r.download){++todo;bytes+=r.zip_bytes.value_or(0);}}J body={{"start_year",start},{"end_year",end},{"refresh_years",2},{"rows",rows},{"n_download",todo},{"n_up_to_date",static_cast<int>(result.plan.size())-todo},{"download_bytes",bytes},{"disk_free_bytes",free_bytes()}};return {200,body.dump()};}catch(const std::exception&e){return {502,J{{"detail",e.what()}}.dump()};}}
EvaluationResponse other_data_pull_response(std::string_view body){int years=5;try{if(!body.empty()){auto request=J::parse(body);if(request.contains("years")){if(!request["years"].is_number_integer())return {422,"{\"detail\":\"years must be an integer\"}"};years=request["years"].get<int>();}}}catch(...){return {422,"{\"detail\":\"invalid request body\"}"};}if(years<1||years>20)return {422,error_body(years<1?"greater_than_equal":"less_than_equal",years<1?"Input should be greater than or equal to 1":"Input should be less than or equal to 20",years).dump()};{std::lock_guard<std::mutex>g(lock);if(job.state=="running")return {409,"{\"detail\":\"Já existe uma coleta em andamento.\"}"};int end=year_now();job.state="running";job.step="coleta";job.started_at=now();job.finished_at.clear();job.start_year=end-years+1;job.end_year=end;job.has_returncode=false;job.has_downloaded=false;job.log.clear();job.log.push_back("Iniciando coleta CVM de "+std::to_string(job.start_year)+" a "+std::to_string(end));}std::thread(run_pull,years).detach();return other_data_status_response();}
}
