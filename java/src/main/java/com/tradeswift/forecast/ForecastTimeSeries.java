package com.tradeswift.forecast;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeswift.math.LegacyNumpyRandom;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import ml.dmlc.xgboost4j.java.XGBoostError;

/** Expanding-window calendar regression from learning_xgboost.py. */
public final class ForecastTimeSeries {
    private ForecastTimeSeries() {}

    public static float[] createFeatures(LocalDate day) {
        return new float[]{day.getYear(), day.getMonthValue(), day.getDayOfMonth(),
                day.getDayOfWeek().getValue() - 1, day.getDayOfYear(),
                day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), day.get(IsoFields.QUARTER_OF_YEAR)};
    }

    private static double[] regress(ForecastSide.Data data, int split, int end) throws XGBoostError {
        var train = IntStream.range(0, split).toArray();
        var test = IntStream.range(split, end).toArray();
        float[] predictions = ForecastSide.predict(data, train, test, null, false, 1000);
        return IntStream.range(0, predictions.length).mapToDouble(i -> predictions[i]).toArray();
    }

    private static double rmse(double[] actual, int start, double[] predicted) {
        double ss = 0;
        for (int i = 0; i < predicted.length; ++i) {
            double error = actual[start + i] - predicted[i];
            ss += error * error;
        }
        return Math.sqrt(ss / predicted.length);
    }

    public static Map<String, Object> report() throws XGBoostError {
        var rng = new LegacyNumpyRandom(42);
        var dates = new ArrayList<String>();
        double[] actual = new double[100];
        float[] labels = new float[100];
        float[][] features = new float[100][];
        for (int i = 0; i < actual.length; i++) {
            var date = LocalDate.of(2020, 1, 1).plusDays(i);
            dates.add(date.toString());
            features[i] = createFeatures(date);
            actual[i] = Math.sin(i * (20.0 / 99)) + .1 * rng.normal();
            labels[i] = (float) actual[i];
        }
        var series = new ForecastSide.Data(dates, features, labels);
        int train = 80, folds = 5, block = train / (folds + 1);
        double[] scores = new double[folds];
        for (int i = 0; i < folds; i++) {
            int split = train - (folds - i) * block;
            scores[i] = rmse(actual, split, regress(series, split, split + block));
        }
        var forecast = regress(series, train, actual.length);
        var meta = Map.of("cv", scores, "mean_cv", Arrays.stream(scores).average().orElseThrow(),
                "rmse", rmse(actual, train, forecast));
        return Map.of("data", List.of(
                Map.of("type", "scatter", "mode", "lines", "name", "Actual", "x", dates, "y", actual),
                Map.of("type", "scatter", "mode", "lines", "name", "Forecast",
                        "x", dates.subList(train, actual.length), "y", forecast)),
                "layout", Map.of("title", "Time Series Forecast using XGBoost", "meta", meta,
                        "xaxis", Map.of("title", "Date"), "yaxis", Map.of("title", "Value")));
    }

    public static void main(String[] args) throws Exception {
        System.out.println(new ObjectMapper().writeValueAsString(report()));
    }
}
