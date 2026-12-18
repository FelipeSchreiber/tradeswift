package com.tradeswift.math;

/** Numerical cores used by signals_others/correlation.py anomaly analysis. */
public final class AnomalyMeasures {
    private AnomalyMeasures() {}

    public static double determinant(double[][] matrix) {
        int n = validateSquare(matrix);
        double[][] a = copy(matrix);
        double det = 1;
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++)
                if (Math.abs(a[row][col]) > Math.abs(a[pivot][col])) pivot = row;
            if (a[pivot][col] == 0) return 0;
            if (pivot != col) { double[] t = a[pivot]; a[pivot] = a[col]; a[col] = t; det = -det; }
            double value = a[col][col]; det *= value;
            for (int row = col + 1; row < n; row++) {
                double factor = a[row][col] / value;
                for (int j = col + 1; j < n; j++) a[row][j] -= factor * a[col][j];
            }
        }
        return det;
    }

    /** scipy.spatial.distance.mahalanobis(x, zero, inverse(covariance)); singular covariance yields NaN. */
    public static double mahalanobisFromZero(double[] values, double[][] covariance) {
        int n = validateSquare(covariance);
        if (values == null || values.length != n) throw new IllegalArgumentException("vector and covariance dimensions must match");
        double[][] a = new double[n][2 * n];
        for (int i = 0; i < n; i++) { System.arraycopy(covariance[i], 0, a[i], 0, n); a[i][n + i] = 1; }
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++) if (Math.abs(a[row][col]) > Math.abs(a[pivot][col])) pivot = row;
            if (Math.abs(a[pivot][col]) < 1e-15) return Double.NaN;
            double[] t = a[pivot]; a[pivot] = a[col]; a[col] = t;
            double d = a[col][col]; for (int j = 0; j < 2 * n; j++) a[col][j] /= d;
            for (int row = 0; row < n; row++) if (row != col) {
                double f = a[row][col]; for (int j = 0; j < 2 * n; j++) a[row][j] -= f * a[col][j];
            }
        }
        double q = 0;
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) q += values[i] * a[i][n + j] * values[j];
        return q < 0 && q > -1e-12 ? 0 : Math.sqrt(q);
    }

    private static int validateSquare(double[][] m) {
        if (m == null || m.length == 0) throw new IllegalArgumentException("matrix must be non-empty and square");
        for (double[] row : m) if (row == null || row.length != m.length) throw new IllegalArgumentException("matrix must be non-empty and square");
        return m.length;
    }
    private static double[][] copy(double[][] m) { double[][] c = new double[m.length][]; for (int i=0;i<m.length;i++) c[i]=m[i].clone(); return c; }
}
