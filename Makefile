CXX ?= g++
CXXFLAGS ?= -std=c++17 -O2 -Wall -Wextra -Wpedantic -pthread
BUILD_DIR ?= build
SERVER := $(BUILD_DIR)/tradeswift-api
PRICING_TEST := $(BUILD_DIR)/black-scholes-test
VOLATILITY_TEST := $(BUILD_DIR)/volatility-models-test
LOCAL_VOL_TEST := $(BUILD_DIR)/local-vol-surface-test
SIMULATION_TEST := $(BUILD_DIR)/log-spot-simulation-test
MATH_SOURCES := cpp/black_scholes.cpp cpp/volatility_models.cpp cpp/local_vol_surface.cpp cpp/log_spot_simulation.cpp
MATH_HEADERS := cpp/black_scholes.hpp cpp/volatility_models.hpp cpp/local_vol_surface.hpp cpp/log_spot_simulation.hpp

.PHONY: all test clean

all: $(SERVER)

$(SERVER): cpp/main.cpp cpp/evaluation.cpp cpp/evaluation.hpp $(MATH_SOURCES) $(MATH_HEADERS) third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/main.cpp cpp/evaluation.cpp $(MATH_SOURCES) -o $@

$(PRICING_TEST): tests/black_scholes_test.cpp cpp/black_scholes.cpp cpp/black_scholes.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/black_scholes_test.cpp cpp/black_scholes.cpp -o $@

$(VOLATILITY_TEST): tests/volatility_models_test.cpp cpp/volatility_models.cpp cpp/volatility_models.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/volatility_models_test.cpp cpp/volatility_models.cpp -o $@

$(LOCAL_VOL_TEST): tests/local_vol_surface_test.cpp $(MATH_SOURCES) $(MATH_HEADERS)
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/local_vol_surface_test.cpp $(MATH_SOURCES) -o $@

$(SIMULATION_TEST): tests/log_spot_simulation_test.cpp $(MATH_SOURCES) $(MATH_HEADERS)
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/log_spot_simulation_test.cpp $(MATH_SOURCES) -o $@

test: $(SERVER) $(PRICING_TEST) $(VOLATILITY_TEST) $(LOCAL_VOL_TEST) $(SIMULATION_TEST)
	bash tests/http_contract.sh "$(abspath $(SERVER))"
	$(PRICING_TEST)
	$(VOLATILITY_TEST)
	$(LOCAL_VOL_TEST)
	$(SIMULATION_TEST)
	node tests/evaluation_contract.js "$(abspath $(SERVER))"

clean:
	rm -rf $(BUILD_DIR)
