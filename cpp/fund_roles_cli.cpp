#include "fund_roles.hpp"

#include <cstdlib>
#include <iostream>
#include <stdexcept>

int main(int argc, char **argv) {
  try {
    if (argc > 4)
      throw std::invalid_argument("Usage: fund-roles [tp_fundo_corrigido.csv] "
                                  "[cda_dir] [role_corrigido.csv]");
    const char *lake = std::getenv("TRADESWIFT_DATA_LAKE");
    const std::filesystem::path root(lake && *lake ? lake : "data_lake");
    const auto funds = argc > 1
                           ? std::filesystem::path(argv[1])
                           : root / "cvm/asset_nav_aum/tp_fundo_corrigido.csv";
    const auto directory = argc > 2 ? std::filesystem::path(argv[2])
                                    : root / "cvm/cda_cotas_fundos";
    const auto output = argc > 3 ? std::filesystem::path(argv[3])
                                 : root / "funds/role_corrigido.csv";
    auto count =
        tradeswift::funds::classify_fund_roles(funds, directory, output);
    std::cout << "Salvo " << output << " (" << count << " linhas)\n";
    return 0;
  } catch (const std::exception &ex) {
    std::cerr << ex.what() << '\n';
    return 2;
  }
}
