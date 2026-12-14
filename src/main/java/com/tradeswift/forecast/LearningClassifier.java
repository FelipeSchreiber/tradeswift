package com.tradeswift.forecast;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeswift.math.LegacyNumpyRandom;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;

/** Seeded binary and Iris classification exercises, including the second tree of the full fit. */
public final class LearningClassifier {
    private LearningClassifier() {}

    public static Map<String,Object> evaluate(Path input, Path output) throws Exception {
        List<float[]> features = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        try (var csv = CSVParser.parse(input, StandardCharsets.UTF_8, CSVFormat.DEFAULT)) {
            for (var row : csv) {
                int width = row.size() - 1;
                if ((width != 4 && width != 8) || row.get(width).isEmpty())
                    throw new IllegalArgumentException("expected four or eight features and a label");
                var values = new float[width];
                for (int j = 0; j < width; ++j) {
                    values[j] = Float.parseFloat(row.get(j));
                    if (!Float.isFinite(values[j])) throw new IllegalArgumentException("invalid feature");
                }
                features.add(values);
                labels.add(row.get(width));
            }
        }
        var names = new ArrayList<>(new TreeSet<>(labels));
        int n = labels.size();
        if (n < 10 || names.size() < 2)
            throw new IllegalArgumentException("expected ten observations and at least two classes");
        float[] encoded = new float[n];
        for (int i = 0; i < n; ++i) encoded[i] = names.indexOf(labels.get(i));
        var data = new ForecastSide.Data(List.of(), features.toArray(float[][]::new), encoded);
        int[] order = new LegacyNumpyRandom(7).permutation(n);
        int split = (int)Math.ceil(.33 * n);
        int[] test = Arrays.copyOf(order, split);
        int[] train = Arrays.copyOfRange(order, split, n);
        Map<String,Object> config = names.size() == 2 ? Map.of()
                : Map.of("objective", "multi:softmax", "num_class", names.size());
        float[] values = ForecastSide.predictAt(data, train, test, null, true, new int[]{100}, config)[0];
        var report = new LinkedHashMap<String,Object>();
        report.put("classes", names);
        int[] predictions = new int[test.length];
        int correct = 0;
        for (int i = 0; i < test.length; ++i) {
            predictions[i] = names.size() == 2 ? (values[i] > .5f ? 1 : 0) : (int)values[i];
            if (predictions[i] == encoded[test[i]]) ++correct;
        }
        report.put("predictions", predictions);
        report.put("accuracy", (double)correct / test.length);
        if (names.size() == 2) report.put("fold_scores", ForecastSide.crossValidate(data, 10, new int[n]));
        Files.createDirectories(output);
        Path model = output.resolve("classifier.json");
        ForecastSide.predictAt(data, IntStream.range(0, n).toArray(), new int[]{0}, model, true, new int[]{100}, config);
        var tree = new ObjectMapper().readTree(model.toFile()).at("/learner/gradient_booster/model/trees/1");
        if (tree.isMissingNode()) throw new IllegalStateException("missing decision tree");
        report.put("tree", tree);
        return report;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Usage: LearningClassifier <data.csv> <output_dir>");
        System.out.println(new ObjectMapper().writeValueAsString(evaluate(Path.of(args[0]), Path.of(args[1]))));
    }
}
