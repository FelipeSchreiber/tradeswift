#include "ibov_ticker_map.hpp"
#include "csv.hpp"
#include <algorithm>
#include <cctype>
#include <fstream>
#include <map>
#include <regex>
#include <set>
#include <string>
#include <vector>
namespace tradeswift {
namespace {
using Row=std::map<std::string,std::string>;
std::string latin1_utf8(const std::string&s){std::string out;for(unsigned char c:s){if(c<128)out.push_back(static_cast<char>(c));else{out.push_back(static_cast<char>(0xc0|(c>>6)));out.push_back(static_cast<char>(0x80|(c&63)));}}return out;}
std::string get(const Row&r,const std::string&k){auto i=r.find(k);return i==r.end()?"":i->second;}
std::string upper(std::string s){for(char&c:s)c=static_cast<char>(std::toupper(static_cast<unsigned char>(c)));return s;}
std::vector<std::filesystem::path> files(const std::filesystem::path&dir,const std::string&prefix){std::vector<std::filesystem::path>out;if(std::filesystem::exists(dir))for(const auto&e:std::filesystem::directory_iterator(dir))if(e.is_regular_file()&&e.path().filename().string().rfind(prefix,0)==0&&e.path().extension()==".csv")out.push_back(e.path());std::sort(out.begin(),out.end());return out;}
std::vector<Row> read(const std::filesystem::path&p,char delimiter,bool latin){std::ifstream f(p,std::ios::binary);if(!f)return {};std::string content((std::istreambuf_iterator<char>(f)),{});auto records=parse_delimited(content,delimiter);std::vector<Row>out;if(records.empty())return out;auto convert=[&](const std::string&s){return latin?latin1_utf8(s):s;};for(std::size_t i=1;i<records.size();++i){Row row;for(std::size_t j=0;j<records[0].size();++j)row[convert(records[0][j])]=j<records[i].size()?convert(records[i][j]):"";out.push_back(std::move(row));}return out;}
std::vector<Row> read_many(const std::vector<std::filesystem::path>&paths){std::vector<Row>out;for(auto&p:paths){auto rows=read(p,';',true);out.insert(out.end(),rows.begin(),rows.end());}return out;}
std::string normalize(std::string s){while(!s.empty()&&std::isspace(static_cast<unsigned char>(s.front())))s.erase(s.begin());while(!s.empty()&&std::isspace(static_cast<unsigned char>(s.back())))s.pop_back();try{std::size_t n=0;long long value=std::stoll(s,&n);if(n==s.size())return std::to_string(value);}catch(...){}return s;}
std::string clean_sector(std::string s){const std::string prefix="Emp. Adm. Part. - ";if(s.rfind(prefix,0)==0)s.erase(0,prefix.size());if(s=="Const. Civil, Mat. Const. e Decoração")return "Construção Civil, Mat. Constr. e Decoração";if(s=="Máqs., Equip., Veíc. e Peças")return "Máquinas, Equipamentos, Veículos e Peças";return s.empty()?"Sem setor":s;}
bool financial(const std::string&s){auto lower=s;std::transform(lower.begin(),lower.end(),lower.begin(),[](unsigned char c){return static_cast<char>(std::tolower(c));});for(auto token:{"bancos","intermedia","seguradoras","arrendamento","securitiza"})if(lower.find(token)!=std::string::npos)return true;return false;}
std::string quote(const std::string&s){if(s.find_first_of(",\"\r\n")==std::string::npos)return s;std::string out="\"";for(char c:s){if(c=='"')out+='"';out+=c;}return out+'"';}
}
std::filesystem::path build_ibov_ticker_map(const std::filesystem::path&ibov,const std::filesystem::path&fca,const std::filesystem::path&overrides){
 auto compfiles=files(ibov/"composition","ibov_decomposition_");if(compfiles.empty())throw std::runtime_error("No IBOV composition snapshot found");auto comp=read(compfiles.back(),',',false);std::set<std::string>tickers;for(auto&r:comp)tickers.insert(upper(get(r,"ticker")));
 const std::regex pattern("^[A-Z0-9]{4}[0-9]{1,2}$");auto vm=read_many(files(fca,"fca_cia_aberta_valor_mobiliario_"));std::stable_sort(vm.begin(),vm.end(),[](auto&a,auto&b){return get(a,"Data_Referencia")<get(b,"Data_Referencia");});std::map<std::string,std::string>by_ticker,by_root;for(auto&r:vm){auto t=upper(get(r,"Codigo_Negociacao"));if(!std::regex_match(t,pattern))continue;by_ticker[t]=get(r,"CNPJ_Companhia");by_root[t.substr(0,4)]=get(r,"CNPJ_Companhia");}
 auto general=read_many(files(fca,"fca_cia_aberta_geral_"));std::stable_sort(general.begin(),general.end(),[](auto&a,auto&b){return get(a,"Data_Referencia")<get(b,"Data_Referencia");});std::map<std::string,Row>by_cnpj,by_cvm;for(auto&r:general){r["cd_cvm"]=normalize(get(r,"Codigo_CVM"));by_cnpj[get(r,"CNPJ_Companhia")]=r;by_cvm[get(r,"cd_cvm")]=r;}
 std::map<std::string,std::string>override_map;for(auto&r:read(overrides,',',false))override_map[upper(get(r,"ticker"))]=normalize(get(r,"cd_cvm"));
 const std::vector<std::string>columns={"ticker","cd_cvm","cnpj","denom_cia","setor","setor_cvm","financeira","match_method"};std::vector<Row>out;
 for(const auto&t:tickers){const Row*info=nullptr;std::string method;auto ov=override_map.find(t);if(ov!=override_map.end()&&by_cvm.count(ov->second)){info=&by_cvm.at(ov->second);method="override";}else if(by_ticker.count(t)&&by_cnpj.count(by_ticker[t])){info=&by_cnpj.at(by_ticker[t]);method="fca";}else if(t.size()>=4&&by_root.count(t.substr(0,4))&&by_cnpj.count(by_root[t.substr(0,4)])){info=&by_cnpj.at(by_root[t.substr(0,4)]);method="raiz";}Row r{{"ticker",t},{"match_method",method}};if(info){auto sector=get(*info,"Setor_Atividade");r["cd_cvm"]=get(*info,"cd_cvm");r["cnpj"]=get(*info,"CNPJ_Companhia");r["denom_cia"]=get(*info,"Nome_Empresarial");r["setor"]=clean_sector(sector);r["setor_cvm"]=sector;r["financeira"]=financial(sector)?"True":"False";}out.push_back(std::move(r));}
 auto output=ibov/"processed"/"ibov_ticker_map.csv";std::filesystem::create_directories(output.parent_path());std::ofstream f(output,std::ios::binary);if(!f)throw std::runtime_error("could not write IBOV ticker map");for(std::size_t i=0;i<columns.size();++i){if(i)f<<',';f<<columns[i];}f<<'\n';for(auto&r:out){for(std::size_t i=0;i<columns.size();++i){if(i)f<<',';f<<quote(get(r,columns[i]));}f<<'\n';}return output;
}
}
