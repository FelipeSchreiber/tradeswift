#include "../cpp/cvm_balance_collector.hpp"

#include <arpa/inet.h>
#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>
#include <netinet/in.h>
#include <sys/socket.h>
#include <thread>
#include <unistd.h>

namespace fs=std::filesystem;

int main(){
  const auto root=fs::temp_directory_path()/"tradeswift-balance-collector-test";
  fs::remove_all(root);fs::create_directories(root/"archive-src");
  std::ofstream(root/"archive-src"/"dfp_cia_aberta_2023.csv")<<"CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA\n111;2023-12-31;1;Example\n";
  std::ofstream(root/"archive-src"/"dfp_cia_aberta_BPA_con_2023.csv")<<"asset";
  const auto zip=root/"dfp.zip";
  const auto make_zip="cd '"+(root/"archive-src").string()+"' && zip -qr '"+zip.string()+"' .";
  assert(std::system(make_zip.c_str())==0);
  std::ifstream input(zip,std::ios::binary);const std::string zip_bytes((std::istreambuf_iterator<char>(input)),{});

  const int listener=::socket(AF_INET,SOCK_STREAM,0);assert(listener>=0);
  int reuse=1;setsockopt(listener,SOL_SOCKET,SO_REUSEADDR,&reuse,sizeof(reuse));
  sockaddr_in address{};address.sin_family=AF_INET;address.sin_addr.s_addr=htonl(INADDR_LOOPBACK);address.sin_port=0;
  assert(::bind(listener,reinterpret_cast<sockaddr*>(&address),sizeof(address))==0);
  socklen_t address_size=sizeof(address);assert(getsockname(listener,reinterpret_cast<sockaddr*>(&address),&address_size)==0);
  const int port=ntohs(address.sin_port);assert(::listen(listener,8)==0);
  std::thread server([&]{
    for(int request_index=0;request_index<5;++request_index){
      const int client=::accept(listener,nullptr,nullptr);if(client<0)return;
      std::string request;char chunk[2048];while(request.find("\r\n\r\n")==std::string::npos){const auto count=::recv(client,chunk,sizeof(chunk),0);if(count<=0)break;request.append(chunk,static_cast<std::size_t>(count));}
      const bool head=request.rfind("HEAD ",0)==0;std::string body;
      if(request.find("GET /DFP/DADOS/ ")!=std::string::npos)body="<a href=\"dfp_cia_aberta_2023.zip\">zip</a>";
      else if(request.find("/dfp_cia_aberta_2023.zip ")!=std::string::npos)body=zip_bytes;
      else {const std::string response="HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";::send(client,response.data(),response.size(),0);::close(client);continue;}
      std::string headers="HTTP/1.1 200 OK\r\nContent-Length: "+std::to_string(body.size())+"\r\nETag: \"fixture-v1\"\r\nLast-Modified: Wed, 21 Oct 2015 07:28:00 GMT\r\nConnection: close\r\n\r\n";
      ::send(client,headers.data(),headers.size(),0);if(!head&&!body.empty())::send(client,body.data(),body.size(),0);::close(client);
    }
  });

  tradeswift::cvm::BalanceCollectorOptions options;options.docs={"DFP"};options.destination_root=root/"lake";
  options.start_year=2023;options.end_year=2023;options.statements=std::vector<std::string>{"BPA"};options.scopes={"con"};options.current_year=2025;
  const auto base="http://127.0.0.1:"+std::to_string(port);
  const auto first=tradeswift::cvm::run_balance_collector(options,base);
  assert(first.downloaded==1&&first.plan.size()==1&&first.plan.front().decision=="new");
  assert(fs::exists(root/"lake"/"_manifest.json"));
  {std::ifstream manifest(root/"lake"/"_manifest.json");const std::string contents((std::istreambuf_iterator<char>(manifest)),{});assert(contents.find("fixture-v1")!=std::string::npos);assert(contents.find("\"zip_bytes\"")!=std::string::npos);}
  options.dry_run=true;const auto second=tradeswift::cvm::run_balance_collector(options,base);
  assert(second.downloaded==0&&second.plan.size()==1&&second.plan.front().decision=="skip");
  ::shutdown(listener,SHUT_RDWR);::close(listener);server.join();
  fs::remove_all(root);std::cout<<"CVM balance collector orchestration tests passed\n";
}
