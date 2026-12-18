package com.tradeswift.forecast;

import com.tradeswift.math.LegacyNumpyRandom;
import com.tradeswift.forecast.ForecastSide.Data;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import ml.dmlc.xgboost4j.java.XGBoostError;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

import static com.tradeswift.forecast.ForecastSide.predict;
import static com.tradeswift.forecast.ForecastSide.predictAt;

/** Optional sign regression and classifier selection from model_selection_for_side.py. */
public final class ForecastSelection {
    private ForecastSelection() {}
    private record Fold(int[] train, int[] test) {}

    private static int[] range(int start, int end, int step) {
        return IntStream.iterate(start, i -> i <= end, i -> i + step).toArray();
    }

    private static Fold split(int[] rows, int[] assignments, int fold) {
        int[] train = IntStream.range(0, rows.length).filter(i -> assignments[i] != fold).map(i -> rows[i]).toArray();
        int[] test = IntStream.range(0, rows.length).filter(i -> assignments[i] == fold).map(i -> rows[i]).toArray();
        return new Fold(train, test);
    }

    // StratifiedKFold allocates sorted labels round-robin, then optionally
    // shuffles each class in encounter order with the same RandomState.
    private static List<Fold> stratified(Data data, int[] rows, int k, boolean shuffle) {
        var rng = new LegacyNumpyRandom(7);
        int offset = 0;
        int[] assignments = new int[rows.length];
        float first = data.labels()[rows[0]];
        for (float label : new float[]{first, 1 - first}) {
            int[] positions = IntStream.range(0, rows.length).filter(i -> data.labels()[rows[i]] == label).toArray();
            if (positions.length < 2) throw new IllegalArgumentException("constant target in stratified training fold");
            int[] folds = IntStream.range(offset, offset + positions.length).map(i -> i % k).sorted().toArray();
            offset += positions.length;
            int[] perm = shuffle ? rng.permutation(positions.length) : IntStream.range(0, positions.length).toArray();
            for (int i = 0; i < positions.length; ++i) assignments[positions[i]] = folds[perm[i]];
        }
        List<Fold> result = new ArrayList<>();
        for (int i = 0; i < k; ++i) result.add(split(rows, assignments, i));
        return result;
    }

    private static double mse(Data data, int[] rows, float[] values, boolean classify) {
        double sum = 0;
        for (int i = 0; i < rows.length; ++i) {
            double value = classify ? (values[i] > .5f ? 1 : 0) : values[i];
            double error = value - data.labels()[rows[i]];
            sum += error * error;
        }
        return sum / rows.length;
    }

    private static Map<String,Object> regression(Data data, Fold holdout, Path output, String asset)
            throws XGBoostError, IOException {
        int n = data.labels().length;
        int[] order = new LegacyNumpyRandom(7).permutation(n);
        var report = new LinkedHashMap<String,Object>();
        float[] signals = new float[n];
        for (int k : new int[]{5, 10}) {
            int[] assignments = new int[n];
            int offset = 0;
            for (int f = 0; f < k; ++f)
                for (int i = 0; i < n/k + (f < n%k ? 1 : 0); ++i) assignments[order[offset++]] = f;
            Double[] scores = new Double[k];
            for (int f = 0; f < k; ++f) {
                Fold rows = split(range(0, n-1, 1), assignments, f);
                float[] values = predict(data, rows.train, rows.test, null, false, 100);
                for (int i = 0; i < rows.test.length; ++i) signals[rows.test[i]] = values[i];
                double mean = Arrays.stream(rows.test).mapToDouble(i -> data.labels()[i]).average().orElseThrow();
                double error = mse(data, rows.test, values, false);
                double variance = mean * (1 - mean); // Python converts returns to signs before regression.
                if (rows.test.length > 1) scores[f] = variance == 0 ? (error == 0 ? 1. : 0.) : 1 - error / variance;
            }
            report.put(Integer.toString(k), scores);
        }
        float[] values = predict(data, holdout.train, holdout.test, output.resolve("model_" + asset + ".ubj"), false, 100);
        report.put("test_rows", holdout.test);
        report.put("holdout", values);
        report.put("mse", 10000 * mse(data, holdout.test, values, false));
        report.put("signals", signals);
        report.put("truth", Arrays.stream(holdout.test).map(i -> (int)data.labels()[i]).toArray());
        var format = CSVFormat.DEFAULT.builder().setHeader("date", "signal").setRecordSeparator("\n").build();
        try (var writer = new CSVPrinter(Files.newBufferedWriter(output.resolve("market_forecast_" + asset + ".csv")), format)) {
            for (int i = 0; i < n; ++i) writer.printRecord(data.dates().get(i), signals[i]);
        }
        return report;
    }

    private static Map<String,Object> gridSearch(Data data, Fold holdout, Path model, boolean sample) throws XGBoostError {
        ForecastSide.validateTrainingFold(data, holdout.train, 0);
        var folds = stratified(data, holdout.train, 5, false);
        int[] limits = range(50, sample ? 100 : 500, 50);
        var report = new LinkedHashMap<String,Object>();
        var params = new ArrayList<Map<String,Object>>();
        var scores = new ArrayList<Double>();
        double best = Double.NEGATIVE_INFINITY;
        int trees = 0;
        var chosen = new LinkedHashMap<String,Object>();
        for (int col : range(3, 10, sample ? 7 : 1)) {
            for (int lr : range(1, 20, sample ? 19 : 1)) {
                for (int depth : range(3, sample ? 5 : 11, 2)) {
                    Map<String,Object> settings = Map.of("colsample_bytree", col/10., "learning_rate", lr/100., "max_depth", depth);
                    double[] sums = new double[limits.length];
                    for (Fold fold : folds) {
                        float[][] predictions = predictAt(data, fold.train, fold.test, null, true, limits, settings);
                        for (int i = 0; i < limits.length; ++i) sums[i] -= mse(data, fold.test, predictions[i], true);
                    }
                    for (int i = 0; i < limits.length; ++i) {
                        double score = sums[i] / folds.size();
                        var candidate = new LinkedHashMap<>(settings);
                        candidate.put("n_estimators", limits[i]);
                        params.add(candidate);
                        scores.add(score);
                        if (score > best) {
                            best = score;
                            report.put("best", candidate);
                            chosen = new LinkedHashMap<>(settings);
                            trees = limits[i];
                        }
                    }
                }
            }
        }
        report.put("params", params);
        report.put("scores", scores);
        // Find the first minimum before ten rounds without improvement.
        float[][] stages = predictAt(data, holdout.train, holdout.test, null, true, range(1, trees, 1), chosen);
        int rounds = 0;
        double loss = Double.POSITIVE_INFINITY;
        for (int i = 0; i < trees && i - rounds < 10; ++i) {
            double error = mse(data, holdout.test, stages[i], false);
            if (error < loss) {
                loss = error;
                rounds = i + 1;
            }
        }
        float[] fit = predictAt(data, holdout.train, holdout.test, model, true, new int[]{rounds}, chosen)[0];
        report.put("rounds", rounds);
        report.put("holdout", IntStream.range(0, fit.length).map(i -> fit[i] > .5f ? 1 : 0).toArray());
        var full = stratified(data, range(0, data.labels().length - 1, 1), 10, true);
        var depthScores = new ArrayList<Double>();
        for (int depth : range(1, 9, 2)) {
            chosen.put("max_depth", depth);
            double total = 0;
            for (Fold fold : full) {
                float[] values = predictAt(data, fold.train, fold.test, null, true, new int[]{trees}, chosen)[0];
                double sum = 0;
                double eps = Math.ulp(1f);
                for (int i = 0; i < values.length; ++i) {
                    double p = Math.clamp((double)values[i], eps, 1 - eps);
                    sum += Math.log(data.labels()[fold.test[i]] == 1 ? p : 1 - p);
                }
                total += sum / fold.test.length;
            }
            depthScores.add(total / full.size());
        }
        report.put("depth_scores", depthScores);
        return report;
    }

    public static Map<String,Object> select(Data data, Path output, String asset, String mode)
            throws XGBoostError, IOException {
        int n = data.labels().length;
        if (n < 10 || data.features().length != n || data.dates().size() != n || data.features()[0].length == 0)
            throw new IllegalArgumentException("model selection requires ten aligned nonempty observations");
        int[] order = new LegacyNumpyRandom(7).permutation(n);
        int split = (int)Math.ceil(.33 * n);
        var holdout = new Fold(Arrays.copyOfRange(order, split, n), Arrays.copyOf(order, split));
        Files.createDirectories(output);
        return switch (mode) {
            case "regression" -> regression(data, holdout, output, asset);
            case "grid", "grid-sample" -> gridSearch(data, holdout, output.resolve("model_" + asset + ".ubj"), mode.equals("grid-sample"));
            default -> throw new IllegalArgumentException("unknown selection mode");
        };
    }
}
