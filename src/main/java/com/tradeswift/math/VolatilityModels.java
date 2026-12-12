package com.tradeswift.math;

public final class VolatilityModels {
    public record SviParams(double a, double b, double rho, double m, double sigma) {}
    public record SabrParams(double alpha, double beta, double rho, double nu) {}

    private VolatilityModels() {}

    public static double marketVolatility(double k, double time) {
        double atm = .105 + .035 * Math.sqrt(time);
        double skew = .10 + .22 * Math.exp(-1.5 * time);
        double curvature = .20 + .90 * Math.exp(-2 * time);
        return atm + skew * k + curvature * k * k;
    }

    public static double sviTotalVariance(double k, SviParams p) {
        double d = k - p.m();
        return p.a() + p.b() * (p.rho() * d + Math.sqrt(d * d + p.sigma() * p.sigma()));
    }

    public static double sviImpliedVol(double k, double time, SviParams p) {
        return Math.sqrt(Math.max(sviTotalVariance(k, p), 1e-10) / time);
    }

    public static double sabrVol(double forward, double strike, double time, SabrParams p) {
        double oneMinusBeta = 1 - p.beta();
        double fkBeta = Math.pow(forward * strike, oneMinusBeta / 2);
        double logFk = Math.log(forward / strike);
        double z = (p.nu() / p.alpha()) * fkBeta * logFk;
        double root = Math.sqrt(1 - 2 * p.rho() * z + z * z);
        double xz = Math.log((root + z - p.rho()) / (1 - p.rho()));
        double zOverX = Math.abs(z) < 1e-7 ? 1 : z / (xz == 0 ? 1e-12 : xz);
        double logSquared = logFk * logFk;
        double betaSquared = oneMinusBeta * oneMinusBeta;
        double a = p.alpha() / (fkBeta * (1 + betaSquared * logSquared / 24
                + betaSquared * betaSquared * logSquared * logSquared / 1920));
        double b = 1 + (betaSquared * p.alpha() * p.alpha() / (24 * fkBeta * fkBeta)
                + p.rho() * p.beta() * p.nu() * p.alpha() / (4 * fkBeta)
                + (2 - 3 * p.rho() * p.rho()) * p.nu() * p.nu() / 24) * time;
        return a * zOverX * b;
    }
}
