#include "anomaly_measures.hpp"
#include <cmath>
#include <stdexcept>

namespace tradeswift::anomaly_measures {
namespace {
std::size_t validate(const std::vector<std::vector<double>>& m) {
  if (m.empty()) throw std::invalid_argument("matrix must be non-empty and square");
  for (const auto& row : m) if (row.size() != m.size()) throw std::invalid_argument("matrix must be non-empty and square");
  return m.size();
}
}
double determinant(const std::vector<std::vector<double>>& matrix) {
  const auto n=validate(matrix); auto a=matrix; double det=1;
  for(std::size_t c=0;c<n;++c) {
    std::size_t p=c; for(std::size_t r=c+1;r<n;++r) if(std::abs(a[r][c])>std::abs(a[p][c]))p=r;
    if(a[p][c]==0)return 0;
    if(p!=c){std::swap(a[p],a[c]);det=-det;}
    const double d=a[c][c];det*=d;
    for(std::size_t r=c+1;r<n;++r){const double f=a[r][c]/d;for(std::size_t j=c+1;j<n;++j)a[r][j]-=f*a[c][j];}
  }
  return det;
}
double mahalanobis_from_zero(const std::vector<double>& values,const std::vector<std::vector<double>>& covariance) {
  const auto n=validate(covariance); if(values.size()!=n)throw std::invalid_argument("vector and covariance dimensions must match");
  std::vector<std::vector<double>> a(n,std::vector<double>(2*n));
  for(std::size_t i=0;i<n;++i){for(std::size_t j=0;j<n;++j)a[i][j]=covariance[i][j];a[i][n+i]=1;}
  for(std::size_t c=0;c<n;++c){
    std::size_t p=c;for(std::size_t r=c+1;r<n;++r)if(std::abs(a[r][c])>std::abs(a[p][c]))p=r;
    if (std::abs(a[p][c]) < 1e-15) return NAN;
    std::swap(a[p], a[c]);
    const double d = a[c][c];
    for (double& x : a[c]) x /= d;
    for(std::size_t r=0;r<n;++r)if(r!=c){const double f=a[r][c];for(std::size_t j=0;j<2*n;++j)a[r][j]-=f*a[c][j];}
  }
  double q=0;for(std::size_t i=0;i<n;++i)for(std::size_t j=0;j<n;++j)q+=values[i]*a[i][n+j]*values[j];
  return q<0&&q>-1e-12?0:std::sqrt(q);
}
}
