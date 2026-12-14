package com.tradeswift.forecast;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeswift.math.LegacyNumpyRandom;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ml.dmlc.xgboost4j.java.Booster;
import ml.dmlc.xgboost4j.java.DMatrix;
import ml.dmlc.xgboost4j.java.XGBoost;
import ml.dmlc.xgboost4j.java.XGBoostError;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Direction classification and out-of-fold signal export from model_selection_for_side.py. */
public final class ForecastSide {
    private ForecastSide() {}
    private static final Set<String> MISSING = Set.of("", "nan", "NaN", "NA", "N/A", "null", "None");
    private static final List<String> ASSETS = List.of("di", "ibov", "usdbrl");
    public record Data(List<String> dates, float[][] features, float[] labels) {}
    public record Scores(@JsonProperty("5") double[] five, @JsonProperty("10") double[] ten,
                         @JsonProperty("test_rows") int[] testRows, int[] holdout) {}

    private record Table(List<String> names, int date, List<String[]> rows) {
        static Table load(Path file) throws IOException {
            var format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build();
            try (var csv = CSVParser.parse(file, StandardCharsets.UTF_8, format)) {
                List<String> names = csv.getHeaderNames();
                int date = names.indexOf("date");
                if (date < 0) throw new IllegalArgumentException("missing date");
                List<String[]> rows = new ArrayList<>();
                for (var row : csv) {
                    if (!row.isConsistent()) throw new IllegalArgumentException("forecast CSV row width mismatch");
                    rows.add(row.toList().toArray(String[]::new));
                }
                return new Table(names, date, rows);
            }
        }

        void dropMissing() {
            rows.removeIf(row -> Arrays.stream(row).anyMatch(MISSING::contains));
        }
    }

    private static double numeric(String text) {
        double value = Double.parseDouble(text);
        if (!Double.isFinite(value)) throw new IllegalArgumentException("non-finite forecast value");
        return value;
    }

    public static Data load(Path input, String asset, boolean shiftForOos) throws IOException {
        Table x = Table.load(input.resolve("gathered_data/" + asset + "_x_data.csv"));
        Table y = Table.load(input.resolve("price_data/returns_data_" + asset + ".csv"));
        int target = y.names.indexOf("return");
        if (target < 0) throw new IllegalArgumentException("missing return");
        if (shiftForOos && !y.rows.isEmpty()) {
            for (int i = 1; i < y.rows.size(); ++i)
                y.rows.get(i - 1)[target] = y.rows.get(i)[target];
            y.rows.getLast()[target] = "";
        }
        x.dropMissing();
        y.dropMissing();
        // Match the reference's independent isin filters, preserving each input's row order.
        Set<String> xDates = new HashSet<>(), yDates = new HashSet<>();
        for (var row : y.rows) yDates.add(row[y.date]);
        List<float[]> features = new ArrayList<>();
        List<Set<Double>> distinct = new ArrayList<>();
        for (int i = 0; i < x.names.size(); ++i) distinct.add(new HashSet<>());
        for (var row : x.rows) {
            if (!yDates.contains(row[x.date])) continue;
            xDates.add(row[x.date]);
            var values = new float[row.length - 1];
            for (int i = 0, j = 0; i < row.length; ++i) {
                if (i == x.date) continue;
                double v = numeric(row[i]);
                values[j++] = (float)v;
                if (distinct.get(i).size() < 2) distinct.get(i).add(v);
            }
            features.add(values);
        }
        for (int i = 0; i < distinct.size(); ++i)
            if (i != x.date && distinct.get(i).size() == 1)
                throw new IllegalArgumentException("constant feature " + x.names.get(i));
        Set<Double> targets = new HashSet<>();
        List<String> dates = new ArrayList<>();
        float[] labels = new float[features.size()];
        for (var row : y.rows) {
            if (!xDates.contains(row[y.date])) continue;
            if (dates.size() >= labels.length) throw new IllegalArgumentException("different numbers of feature and target rows");
            double value = numeric(row[y.date == 0 ? 1 : 0]);
            targets.add(value);
            labels[dates.size()] = value > 0 ? 1 : 0;
            dates.add(row[y.date]);
        }
        if (targets.size() == 1) throw new IllegalArgumentException("constant target");
        if (dates.size() != features.size()) throw new IllegalArgumentException("different numbers of feature and target rows");
        return new Data(dates, features.toArray(float[][]::new), labels);
    }

    public static void validateTrainingFold(Data data, int[] rows, int fold) {
        if (data.features.length != data.labels.length || rows.length == 0 || data.features.length == 0)
            throw new IllegalArgumentException("misaligned training data");
        Set<Float> targets = new HashSet<>();
        for (int i : rows) if (!Float.isNaN(data.labels[i])) targets.add(data.labels[i] + 0f);
        if (targets.size() == 1)
            throw new IllegalArgumentException("constant training target in fold " + (fold + 1));
        List<Set<Float>> columns = new ArrayList<>();
        for (int i = 0; i < data.features[0].length; ++i) columns.add(new HashSet<>());
        for (float[] row : data.features) {
            if (row.length != columns.size()) throw new IllegalArgumentException("ragged forecast data");
            for (int j = 0; j < row.length; ++j)
                if (columns.get(j).size() < 2 && !Float.isNaN(row[j])) columns.get(j).add(row[j] + 0f);
        }
        for (var values : columns)
            if (values.size() == 1) throw new IllegalArgumentException("constant feature");
    }

    private static DMatrix matrix(Data data, int[] indices) throws XGBoostError {
        int width = data.features[0].length;
        float[] values = new float[Math.multiplyExact(indices.length, width)];
        for (int i = 0; i < indices.length; ++i) {
            float[] row = data.features[indices[i]];
            if (row.length != width) throw new IllegalArgumentException("ragged forecast data");
            System.arraycopy(row, 0, values, i * width, width);
        }
        return new DMatrix(values, indices.length, width, Float.NaN);
    }

    private static int[] classify(Data data, int[] train, int[] test, Path modelFile) throws XGBoostError {
        float[] probabilities = predict(data, train, test, modelFile, true, 100);
        int[] predictions = new int[test.length];
        for (int i = 0; i < test.length; ++i) predictions[i] = probabilities[i] > .5f ? 1 : 0;
        return predictions;
    }

    static float[] predict(Data data, int[] train, int[] test, Path modelFile,
                           boolean classifier, int rounds) throws XGBoostError {
        return predictAt(data, train, test, modelFile, classifier, new int[]{rounds}, Map.of())[0];
    }

    static float[][] predictAt(Data data, int[] train, int[] test, Path modelFile,
                               boolean classifier, int[] limits, Map<String,Object> settings) throws XGBoostError {
        DMatrix training = matrix(data, train);
        DMatrix validation = null;
        Booster model = null;
        try {
            validation = matrix(data, test);
            float[] labels = new float[train.length];
            for (int i = 0; i < train.length; ++i) labels[i] = data.labels[train[i]];
            training.setLabel(labels);
            Map<String,Object> params = new java.util.HashMap<>();
            params.put("objective", classifier ? "binary:logistic" : "reg:squarederror");
            params.put("tree_method", "hist");
            params.put("nthread", 1);
            params.putAll(settings);
            model = XGBoost.train(training, params, limits[limits.length - 1], Map.of(), null, null);
            if (modelFile != null) model.saveModel(modelFile.toString());
            float[][] predictions = new float[limits.length][test.length];
            for (int k = 0; k < limits.length; ++k) {
                float[][] probabilities = model.predict(validation, false, limits[k]);
                for (int i = 0; i < test.length; ++i) predictions[k][i] = probabilities[i][0];
            }
            return predictions;
        } finally {
            if (model != null) model.dispose();
            if (validation != null) validation.dispose();
            training.dispose();
        }
    }

    private static double[] crossValidate(Data data, int folds, int[] signals) throws XGBoostError {
        int n = data.labels.length;
        int[] order = new LegacyNumpyRandom(7).permutation(n);
        int offset = 0;
        double[] scores = new double[folds];
        for (int fold = 0; fold < folds; ++fold) {
            int size = n / folds + (fold < n % folds ? 1 : 0);
            boolean[] selected = new boolean[n];
            for (int i = 0; i < size; ++i) selected[order[offset++]] = true;
            int[] train = new int[n - size], test = new int[size];
            for (int i = 0, a = 0, b = 0; i < n; ++i) {
                if (selected[i]) test[a++] = i;
                else train[b++] = i;
            }
            int[] predictions = classify(data, train, test, null);
            int correct = 0;
            for (int i = 0; i < size; ++i) {
                signals[test[i]] = predictions[i];
                if (predictions[i] == data.labels[test[i]]) ++correct;
            }
            scores[fold] = (double) correct / size;
        }
        return scores;
    }

    public static Scores forecast(Data data, Path output, String asset, int holdoutSeed)
            throws IOException, XGBoostError {
        int n = data.labels.length;
        if (n < 10 || data.features.length != n || data.dates.size() != n || data.features[0].length == 0)
            throw new IllegalArgumentException("ten-fold classification requires at least ten aligned nonempty observations");
        Files.createDirectories(output);
        int[] signals = new int[n];
        double[] five = crossValidate(data, 5, signals);
        int[] order = new LegacyNumpyRandom(holdoutSeed).permutation(n);
        int split = (int)Math.ceil(.33 * n);
        int[] testRows = Arrays.copyOf(order, split);
        int[] holdout = classify(data, Arrays.copyOfRange(order, split, n), testRows, output.resolve("model_" + asset + ".ubj"));
        double[] ten = crossValidate(data, 10, signals);
        var format = CSVFormat.DEFAULT.builder().setHeader("date", "signal").setRecordSeparator("\n").build();
        try (var writer = new CSVPrinter(Files.newBufferedWriter(output.resolve("market_forecast_" + asset + ".csv")), format)) {
            for (int i = 0; i < n; ++i) writer.printRecord(data.dates.get(i), signals[i]);
        }
        return new Scores(five, ten, testRows, holdout);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 4)
            throw new IllegalArgumentException("Usage: ForecastSide <input_dir> <output_dir> [di|ibov|usdbrl] [regression|grid|grid-sample]");
        Map<String,Object> report = new LinkedHashMap<>();
        for (String asset : args.length >= 3 ? List.of(args[2]) : ASSETS) {
            if (!ASSETS.contains(asset)) throw new IllegalArgumentException("unknown asset");
            Data data = load(Path.of(args[0]), asset, true);
            Path output = Path.of(args[1]);
            report.put(asset, args.length == 4 ? ForecastSelection.select(data, output, asset, args[3])
                                               : forecast(data, output, asset, 7));
        }
        System.out.println(new ObjectMapper().writeValueAsString(report));
    }
}
