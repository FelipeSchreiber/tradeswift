package com.tradeswift.math;

/**
 * Scalar port of src/black_scholes.py's Garman-Kohlhagen calculations.
 * Rates, volatility and theta are annualized; vega and rho are per 1.0.
 * Only the exact option string "call" selects a call; all others select a put.
 * This numerical component does not implement API or full migration parity.
 */
public final class BlackScholes {
    private static final double MIN_TIME = 1e-12;
    private static final double MIN_VOL = 1e-8;
    private static final double SQRT_TWO_PI = Math.sqrt(2 * Math.PI);
    private static final double LOG_SQRT_PI = 0.5 * Math.log(Math.PI);

    private BlackScholes() {}

    public static double forward(double spot, double domesticRate, double foreignRate, double time) {
        return spot * Math.exp((domesticRate - foreignRate) * time);
    }

    public static double price(double spot, double strike, double time, double domesticRate,
                               double foreignRate, double volatility) {
        return price(spot, strike, time, domesticRate, foreignRate, volatility, "call");
    }

    public static double price(double spot, double strike, double time, double domesticRate,
                               double foreignRate, double volatility, String option) {
        Terms t = terms(spot, strike, time, domesticRate, foreignRate, volatility, true);
        double discount = Math.exp(-domesticRate * time);
        return "call".equals(option)
                ? discount * (t.forward * cdf(t.d1) - strike * cdf(t.d2))
                : discount * (strike * cdf(-t.d2) - t.forward * cdf(-t.d1));
    }

    public static double delta(double spot, double strike, double time, double domesticRate,
                               double foreignRate, double volatility) {
        return delta(spot, strike, time, domesticRate, foreignRate, volatility, "call");
    }

    public static double delta(double spot, double strike, double time, double domesticRate,
                               double foreignRate, double volatility, String option) {
        Terms t = terms(spot, strike, time, domesticRate, foreignRate, volatility, false);
        double discount = Math.exp(-foreignRate * time);
        return "call".equals(option) ? discount * cdf(t.d1) : -discount * cdf(-t.d1);
    }

    public static double vega(double spot, double strike, double time, double domesticRate,
                              double foreignRate, double volatility) {
        Terms t = terms(spot, strike, time, domesticRate, foreignRate, volatility, false);
        return spot * Math.exp(-foreignRate * time) * pdf(t.d1) * t.sqrtTime;
    }

    public static double gamma(double spot, double strike, double time, double domesticRate,
                               double foreignRate, double volatility) {
        Terms t = terms(spot, strike, time, domesticRate, foreignRate, volatility, true);
        return Math.exp(-foreignRate * time) * pdf(t.d1) / (spot * t.volatility * t.sqrtTime);
    }

    public static double theta(double spot, double strike, double time, double domesticRate,
                               double foreignRate, double volatility) {
        return theta(spot, strike, time, domesticRate, foreignRate, volatility, "call");
    }

    public static double theta(double spot, double strike, double time, double domesticRate,
                               double foreignRate, double volatility, String option) {
        Terms t = terms(spot, strike, time, domesticRate, foreignRate, volatility, true);
        double foreignDiscount = Math.exp(-foreignRate * time);
        double domesticDiscount = Math.exp(-domesticRate * time);
        double term = -spot * foreignDiscount * pdf(t.d1) * t.volatility / (2 * t.sqrtTime);
        return "call".equals(option)
                ? term + foreignRate * spot * foreignDiscount * cdf(t.d1)
                    - domesticRate * strike * domesticDiscount * cdf(t.d2)
                : term - foreignRate * spot * foreignDiscount * cdf(-t.d1)
                    + domesticRate * strike * domesticDiscount * cdf(-t.d2);
    }

    public static double rho(double spot, double strike, double time, double domesticRate,
                             double foreignRate, double volatility) {
        return rho(spot, strike, time, domesticRate, foreignRate, volatility, "call");
    }

    public static double rho(double spot, double strike, double time, double domesticRate,
                             double foreignRate, double volatility, String option) {
        Terms t = terms(spot, strike, time, domesticRate, foreignRate, volatility, true);
        double factor = strike * time * Math.exp(-domesticRate * time);
        return "call".equals(option) ? factor * cdf(t.d2) : -factor * cdf(-t.d2);
    }

    /**
     * Finds implied volatility on [1e-4, 5], returning NaN for the original
     * near-intrinsic rejection, non-bracketing prices, or non-finite evaluations.
     * Bisection uses the source solver's 1e-8 absolute volatility tolerance.
     */
    public static double impliedVol(double marketPrice, double spot, double strike, double time,
                                    double domesticRate, double foreignRate) {
        return impliedVol(marketPrice, spot, strike, time, domesticRate, foreignRate, "call");
    }

    public static double impliedVol(double marketPrice, double spot, double strike, double time,
                                    double domesticRate, double foreignRate, String option) {
        double intrinsic = price(spot, strike, time, domesticRate, foreignRate, 1e-6, option);
        if (marketPrice <= intrinsic + 1e-12) {
            return Double.NaN;
        }
        double low = 1e-4;
        double high = 5.0;
        double fLow = price(spot, strike, time, domesticRate, foreignRate, low, option) - marketPrice;
        double fHigh = price(spot, strike, time, domesticRate, foreignRate, high, option) - marketPrice;
        if (!Double.isFinite(fLow) || !Double.isFinite(fHigh)) {
            return Double.NaN;
        }
        if (fLow == 0) return low;
        if (fHigh == 0) return high;
        if (Math.copySign(1.0, fLow) == Math.copySign(1.0, fHigh)) return Double.NaN;
        for (int i = 0; i < 200; i++) {
            double mid = low + (high - low) / 2;
            double fMid = price(spot, strike, time, domesticRate, foreignRate, mid, option) - marketPrice;
            if (!Double.isFinite(fMid)) return Double.NaN;
            if (fMid == 0 || (high - low) <= 1e-8) return mid;
            if (Math.copySign(1.0, fMid) == Math.copySign(1.0, fLow)) {
                low = mid;
                fLow = fMid;
            } else {
                high = mid;
            }
        }
        return Double.NaN;
    }

    private static Terms terms(double spot, double strike, double time, double domesticRate,
                               double foreignRate, double volatility, boolean clampVolatility) {
        double forward = forward(spot, domesticRate, foreignRate, time);
        double sqrtTime = Math.sqrt(Math.max(time, MIN_TIME));
        double vol = clampVolatility ? Math.max(volatility, MIN_VOL) : volatility;
        double d1 = (Math.log(forward / strike) + 0.5 * vol * vol * time) / (vol * sqrtTime);
        return new Terms(forward, d1, d1 - vol * sqrtTime, sqrtTime, vol);
    }

    private record Terms(double forward, double d1, double d2, double sqrtTime, double volatility) {}

    private static double pdf(double x) {
        return Math.exp(-0.5 * x * x) / SQRT_TWO_PI;
    }

    // The regularized incomplete gamma at a=1/2 gives erfc without losing the negative tail.
    private static double cdf(double x) {
        if (Double.isNaN(x)) return Double.NaN;
        if (Double.isInfinite(x)) return x > 0 ? 1 : 0;
        double z = 0.5 * x * x;
        if (Double.isInfinite(z)) return x > 0 ? 1 : 0;
        double tail;
        if (z < 1.5) {
            double sum = 2.0;
            double term = sum;
            for (int n = 1; n < 1000; n++) {
                term *= z / (n + 0.5);
                sum += term;
                if (Math.abs(term) <= Math.abs(sum) * 1e-16) break;
            }
            double p = z == 0 ? 0 : sum * Math.exp(-z + 0.5 * Math.log(z) - LOG_SQRT_PI);
            tail = 0.5 * (1 - p);
        } else {
            double b = z + 0.5;
            double c = 1e300;
            double d = 1 / b;
            double h = d;
            for (int n = 1; n < 1000; n++) {
                double a = -n * (n - 0.5);
                b += 2;
                d = a * d + b;
                if (Math.abs(d) < 1e-300) d = 1e-300;
                c = b + a / c;
                if (Math.abs(c) < 1e-300) c = 1e-300;
                d = 1 / d;
                double change = d * c;
                h *= change;
                if (Math.abs(change - 1) < 1e-15) break;
            }
            tail = 0.5 * Math.exp(-z + 0.5 * Math.log(z) - LOG_SQRT_PI) * h;
        }
        return x < 0 ? tail : 1 - tail;
    }
}
