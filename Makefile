CXX ?= g++
CXXFLAGS ?= -std=c++17 -O2 -Wall -Wextra -Wpedantic -pthread
BUILD_DIR ?= build
SERVER := $(BUILD_DIR)/tradeswift-api
PRICING_TEST := $(BUILD_DIR)/black-scholes-test

.PHONY: all test clean

all: $(SERVER)

$(SERVER): cpp/main.cpp cpp/black_scholes.cpp cpp/black_scholes.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/main.cpp cpp/black_scholes.cpp -o $@

$(PRICING_TEST): tests/black_scholes_test.cpp cpp/black_scholes.cpp cpp/black_scholes.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/black_scholes_test.cpp cpp/black_scholes.cpp -o $@

test: $(SERVER) $(PRICING_TEST)
	bash tests/http_contract.sh "$(abspath $(SERVER))"
	$(PRICING_TEST)

clean:
	rm -rf $(BUILD_DIR)
