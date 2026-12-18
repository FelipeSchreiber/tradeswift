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

    /** Flat numeric array paired with a NumPy-style shape. An empty shape is a scalar. */
    public record Array(int[] shape, double[] values) {
        public Array {
            if (shape == null || values == null) throw new IllegalArgumentException("shape and values are required");
            shape = shape.clone();
            values = values.clone();
            int size = 1;
            for (int dimension : shape) {
                if (dimension < 0) throw new IllegalArgumentException("array dimensions cannot be negative");
                size = Math.multiplyExact(size, dimension);
            }
            if (size != values.length) throw new IllegalArgumentException("shape does not match values length");
        }

        @Override public int[] shape() { return shape.clone(); }
        @Override public double[] values() { return values.clone(); }
    }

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

    /**
     * NumPy-style broadcasting for the array inputs accepted by
     * {@code quant.models.options.black_scholes.gk_price}. Each input must have
     * compatible dimensions; rates remain scalar, matching the Python signature.
     */
    public static double[] price(double[] spots, double[] strikes, double[] times,
                                 double domesticRate, double foreignRate, double[] volatilities) {
        return price(spots, strikes, times, domesticRate, foreignRate, volatilities, "call");
    }

    private static Array vector(double[] values) {
        if (values == null) throw new IllegalArgumentException("price inputs must not be null");
        return new Array(new int[] {values.length}, values);
    }

    public static double[] price(double[] spots, double[] strikes, double[] times,
                                 double domesticRate, double foreignRate, double[] volatilities,
                                 String option) {
        Array result = price(vector(spots), vector(strikes), vector(times), domesticRate,
                foreignRate, vector(volatilities), option);
        return result.values();
    }

    public static Array price(Array spots, Array strikes, Array times, double domesticRate,
                              double foreignRate, Array volatilities) {
        return price(spots, strikes, times, domesticRate, foreignRate, volatilities, "call");
    }

    public static Array price(Array spots, Array strikes, Array times, double domesticRate,
                              double foreignRate, Array volatilities, String option) {
        Array[] inputs = {spots, strikes, times, volatilities};
        int[] outputShape = broadcastShape(inputs);
        int outputSize = sizeOf(outputShape);
        double[] output = new double[outputSize];
        int[][] strides = new int[inputs.length][];
        for (int i = 0; i < inputs.length; i++) strides[i] = strides(inputs[i].shape);
        int[] offsets = new int[inputs.length];
        int[] coordinates = new int[outputShape.length];
        for (int flat = 0; flat < outputSize; flat++) {
            int rest = flat;
            for (int axis = outputShape.length - 1; axis >= 0; axis--) {
                coordinates[axis] = rest % outputShape[axis];
                rest /= outputShape[axis];
            }
            for (int i = 0; i < inputs.length; i++) {
                int leading = outputShape.length - inputs[i].shape.length;
                int offset = 0;
                for (int axis = 0; axis < inputs[i].shape.length; axis++) {
                    int coordinate = inputs[i].shape[axis] == 1 ? 0 : coordinates[leading + axis];
                    offset += coordinate * strides[i][axis];
                }
                offsets[i] = offset;
            }
            output[flat] = price(spots.values[offsets[0]], strikes.values[offsets[1]],
                    times.values[offsets[2]], domesticRate, foreignRate,
                    volatilities.values[offsets[3]], option);
        }
        return new Array(outputShape, output);
    }

    private static int[] broadcastShape(Array[] inputs) {
        int rank = 0;
        for (Array input : inputs) {
            if (input == null) throw new IllegalArgumentException("price inputs must not be null");
            rank = Math.max(rank, input.shape.length);
        }
        int[] result = new int[rank];
        java.util.Arrays.fill(result, 1);
        for (Array input : inputs) {
            int offset = rank - input.shape.length;
            for (int axis = 0; axis < input.shape.length; axis++) {
                int dimension = input.shape[axis];
                int current = result[offset + axis];
                if (current != dimension && current != 1 && dimension != 1) {
                    throw new IllegalArgumentException("price inputs cannot be broadcast");
                }
                result[offset + axis] = current == 1 ? dimension : current;
            }
        }
        return result;
    }

    private static int sizeOf(int[] shape) {
        int size = 1;
        for (int dimension : shape) size = Math.multiplyExact(size, dimension);
        return size;
    }

    private static int[] strides(int[] shape) {
        int[] result = new int[shape.length];
        int stride = 1;
        for (int axis = shape.length - 1; axis >= 0; axis--) {
            result[axis] = stride;
            stride = Math.multiplyExact(stride, shape[axis]);
        }
        return result;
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
     * Brent interpolation uses the source solver's 1e-8 absolute volatility tolerance.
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
        double previous = 1e-4, current = 5.0, bracket = previous;
        double fPrevious = price(spot, strike, time, domesticRate, foreignRate, previous, option) - marketPrice;
        double fCurrent = price(spot, strike, time, domesticRate, foreignRate, current, option) - marketPrice;
        if (!Double.isFinite(fPrevious) || !Double.isFinite(fCurrent)) return Double.NaN;
        if (fPrevious == 0) return previous;
        if (fCurrent == 0) return current;
        if (Math.copySign(1.0, fPrevious) == Math.copySign(1.0, fCurrent)) return Double.NaN;
        double fBracket = fPrevious;
        double previousStep = current - previous, step = previousStep;
        for (int i = 0; i < 200; i++) {
            if (fPrevious != 0 && fCurrent != 0
                    && Math.copySign(1.0, fPrevious) != Math.copySign(1.0, fCurrent)) {
                bracket = previous;
                fBracket = fPrevious;
                previousStep = step = current - previous;
            }
            if (Math.abs(fBracket) < Math.abs(fCurrent)) {
                previous = current;
                current = bracket;
                bracket = previous;
                fPrevious = fCurrent;
                fCurrent = fBracket;
                fBracket = fPrevious;
            }
            double tolerance = (1e-8 + 4 * Math.ulp(1.0) * Math.abs(current)) / 2;
            double bisect = (bracket - current) / 2;
            if (fCurrent == 0 || Math.abs(bisect) < tolerance) return current;
            if (Math.abs(previousStep) > tolerance && Math.abs(fCurrent) < Math.abs(fPrevious)) {
                double candidate;
                if (previous == bracket) {
                    candidate = -fCurrent * (current - previous) / (fCurrent - fPrevious);
                } else {
                    double firstSlope = (fPrevious - fCurrent) / (previous - current);
                    double secondSlope = (fBracket - fCurrent) / (bracket - current);
                    candidate = -fCurrent * (fBracket * secondSlope - fPrevious * firstSlope)
                            / (secondSlope * firstSlope * (fBracket - fPrevious));
                }
                if (2 * Math.abs(candidate) < Math.min(Math.abs(previousStep), 3 * Math.abs(bisect) - tolerance)) {
                    previousStep = step;
                    step = candidate;
                } else {
                    previousStep = step = bisect;
                }
            } else {
                previousStep = step = bisect;
            }
            previous = current;
            fPrevious = fCurrent;
            current += Math.abs(step) > tolerance ? step : Math.copySign(tolerance, bisect);
            fCurrent = price(spot, strike, time, domesticRate, foreignRate, current, option) - marketPrice;
            if (!Double.isFinite(fCurrent)) return Double.NaN;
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
