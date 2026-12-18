package com.tradeswift.math;

import java.util.Arrays;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

public final class SmileInterpolation {
    public record Curve(DoubleUnaryOperator volatility, Map<String, Double> parameters) {}

    private SmileInterpolation() {}

    public static Curve fit(double[] strikes, double[] vols, String method) {
        if (strikes.length != vols.length || strikes.length < 2)
            throw new IllegalArgumentException("a smile requires matching arrays with at least two points");
        double[] x = strikes.clone(), y = vols.clone();
        for (int i = 0; i < x.length; i++) {
            if (!Double.isFinite(x[i]) || !Double.isFinite(y[i]) || (i > 0 && x[i] <= x[i - 1]))
                throw new IllegalArgumentException("smile points must be finite and strictly ordered");
        }
        return switch (method) {
            case "linear" -> new Curve(q -> linear(x, y, q), null);
            case "spline" -> new Curve(spline(x, y), null);
            case "poly" -> quadratic(x, y);
            default -> throw new IllegalArgumentException("unsupported interpolation method: " + method);
        };
    }

    private static double linear(double[] x, double[] y, double value) {
        if (value <= x[0]) return y[0];
        if (value >= x[x.length - 1]) return y[y.length - 1];
        int i = interval(x, value);
        return y[i] + (value - x[i]) * (y[i + 1] - y[i]) / (x[i + 1] - x[i]);
    }

    private static int interval(double[] x, double value) {
        int i = Arrays.binarySearch(x, value);
        return Math.max(0, Math.min(x.length - 2, i >= 0 ? i : -i - 2));
    }

    private static DoubleUnaryOperator spline(double[] x, double[] y) {
        int n = x.length;
        double[] diagonal = new double[n], upper = new double[n], rhs = new double[n];
        diagonal[0] = diagonal[n - 1] = 1;
        for (int i = 1; i < n - 1; i++) {
            double left = x[i] - x[i - 1], right = x[i + 1] - x[i];
            diagonal[i] = 2 * (left + right);
            upper[i] = right;
            rhs[i] = 6 * ((y[i + 1] - y[i]) / right - (y[i] - y[i - 1]) / left);
            double factor = left / diagonal[i - 1];
            diagonal[i] -= factor * upper[i - 1];
            rhs[i] -= factor * rhs[i - 1];
        }
        double[] second = new double[n];
        for (int i = n - 2; i > 0; i--) second[i] = (rhs[i] - upper[i] * second[i + 1]) / diagonal[i];
        return value -> {
            int i = interval(x, value);
            double width = x[i + 1] - x[i], a = (x[i + 1] - value) / width, b = 1 - a;
            return a * y[i] + b * y[i + 1]
                    + ((a * a * a - a) * second[i] + (b * b * b - b) * second[i + 1]) * width * width / 6;
        };
    }

    private static Curve quadratic(double[] x, double[] y) {
        if (x.length < 3) throw new IllegalArgumentException("quadratic fit requires at least three points");
        int n = x.length;
        double[][] q = new double[3][n], r = new double[3][3];
        for (int i = 0; i < n; i++) {
            q[0][i] = x[i] * x[i];
            q[1][i] = x[i];
            q[2][i] = 1;
        }
        for (int j = 0; j < 3; j++) {
            for (int k = 0; k < j; k++) {
                for (int i = 0; i < n; i++) r[k][j] += q[k][i] * q[j][i];
                for (int i = 0; i < n; i++) q[j][i] -= r[k][j] * q[k][i];
            }
            for (int i = 0; i < n; i++) r[j][j] = Math.hypot(r[j][j], q[j][i]);
            if (r[j][j] == 0) throw new IllegalArgumentException("rank-deficient smile");
            for (int i = 0; i < n; i++) q[j][i] /= r[j][j];
        }
        double[] coefficients = new double[3];
        for (int j = 2; j >= 0; j--) {
            double value = 0;
            for (int i = 0; i < n; i++) value += q[j][i] * y[i];
            for (int k = j + 1; k < 3; k++) value -= r[j][k] * coefficients[k];
            coefficients[j] = value / r[j][j];
        }
        return new Curve(v -> (coefficients[0] * v + coefficients[1]) * v + coefficients[2],
                Map.of("c2", coefficients[0], "c1", coefficients[1], "c0", coefficients[2]));
    }
}
