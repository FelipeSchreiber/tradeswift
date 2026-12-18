#include "forecast_side.hpp"
#include "legacy_numpy_random.hpp"
#include "../third_party/nlohmann/json.hpp"
#include <cmath>
#include <ctime>
#include <iostream>
#include <numeric>

namespace tradeswift::forecast {
std::vector<float> create_features(const std::tm& date) {
    char iso_week[3];
    if (!std::strftime(iso_week, sizeof(iso_week), "%V", &date))
        throw std::invalid_argument("invalid date");
    return {float(date.tm_year + 1900), float(date.tm_mon + 1), float(date.tm_mday),
            float((date.tm_wday + 6) % 7), float(date.tm_yday + 1),
            float(std::stoi(iso_week)), float(1 + date.tm_mon / 3)};
}

double rmse(const std::vector<double>& actual, int start, const std::vector<float>& predicted) {
    double ss = 0;
    for (size_t i = 0; i < predicted.size(); ++i) {
        double error = actual.at(start + i) - predicted[i];
        ss += error * error;
    }
    return std::sqrt(ss / predicted.size());
}

nlohmann::json time_series_demo() {
    LegacyNumpyRandom random(42);
    SideData series;
    std::vector<double> actual, scores;
    for (int i = 0; i < 100; ++i) {
        std::time_t timestamp = 1577836800 + i * 86400;
        std::tm day{};
        gmtime_r(&timestamp, &day);
        char date[11];
        std::strftime(date, sizeof(date), "%Y-%m-%d", &day);
        series.dates.emplace_back(date);
        series.features.push_back(create_features(day));
        actual.push_back(std::sin(i * (20. / 99)) + .1 * random.normal());
        series.labels.push_back(static_cast<float>(actual.back()));
    }
    constexpr int train = 80, folds = 5, block = train / (folds + 1);
    for (int split = train - folds * block; split < train; split += block)
        scores.push_back(rmse(actual, split, regress(series, split, split + block, 1000)));
    auto forecast = regress(series, train, 100, 1000);
    std::vector<std::string> test_dates(series.dates.begin() + train, series.dates.end());
    using J = nlohmann::json;
    return {
        {"data", J::array({
            {{"type","scatter"},{"mode","lines"},{"name","Actual"},{"x",series.dates},{"y",actual}},
            {{"type","scatter"},{"mode","lines"},{"name","Forecast"},{"x",test_dates},{"y",forecast}}
        })},
        {"layout", {
            {"title","Time Series Forecast using XGBoost"},
            {"xaxis",{{"title","Date"}}},{"yaxis",{{"title","Value"}}},
            {"meta",{{"cv",scores},{"mean_cv",std::accumulate(scores.begin(),scores.end(),0.) / folds},
                     {"rmse",rmse(actual,train,forecast)}}}
        }}
    };
}
}

int main() {
    try {
        std::cout << tradeswift::forecast::time_series_demo().dump() << '\n';
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 2;
    }
}
