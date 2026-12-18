#pragma once
#include <cstdint>
#include <filesystem>
#include <string>
#include <vector>
namespace tradeswift::etl {
struct MockOhlcvBar { std::string date; double open,high,low,close; std::int64_t volume; };
std::vector<MockOhlcvBar> generate_mock_ohlcv(std::size_t n_days,double start_price,
    std::uint64_t seed,double annual_vol,double drift,const std::string& end_date);
std::filesystem::path save_mock_ohlcv(const std::string& asset,const std::filesystem::path& output_root,
    std::size_t n_days=500,double start_price=20.0,std::uint64_t seed=42,
    double annual_vol=.30,double drift=.05,const std::string& end_date="");
}
