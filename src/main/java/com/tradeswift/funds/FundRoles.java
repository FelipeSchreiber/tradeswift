package com.tradeswift.funds;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Structural fund roles derived from CDA fund-share positions. */
public final class FundRoles {
    private FundRoles() {}
    public static final double CONCENTRATION_THRESHOLD = 90.0;

    public record Role(String cnpj, boolean hasCdaPosition, Double topPercentage, String topDestination,
                       boolean feeder, boolean master, String label) {}

    /** Builds the role lookup table from investor → destination → total position value. */
    public static List<Role> buildRoleTable(Set<String> universe,
                                            Map<String, ? extends Map<String, Double>> positions) {
        if (universe == null || positions == null) throw new IllegalArgumentException("universe and positions are required");
        List<String> cnjps = new ArrayList<>(universe);
        cnjps.sort(Comparator.naturalOrder());
        List<Role> preliminary = new ArrayList<>(cnjps.size());
        Set<String> masters = new HashSet<>();
        for (String cnpj : cnjps) {
            Map<String, Double> destinations = positions.get(cnpj);
            double total = destinations == null ? 0.0 : destinations.values().stream().mapToDouble(Double::doubleValue).sum();
            if (destinations == null || destinations.isEmpty() || total <= 0.0) {
                preliminary.add(new Role(cnpj, false, null, null, false, false, "Principal (sem posicao em cotas)"));
                continue;
            }
            String topDestination = null;
            double topValue = Double.NEGATIVE_INFINITY;
            for (var entry : destinations.entrySet()) {
                if (entry.getValue() > topValue) { topDestination = entry.getKey(); topValue = entry.getValue(); }
            }
            double percentage = BigDecimal.valueOf(topValue / total * 100.0).setScale(2, RoundingMode.HALF_EVEN).doubleValue();
            boolean feeder = percentage >= CONCENTRATION_THRESHOLD;
            if (feeder) masters.add(topDestination);
            preliminary.add(new Role(cnpj, true, percentage, topDestination, feeder, false, ""));
        }
        List<Role> result = new ArrayList<>(preliminary.size());
        for (Role row : preliminary) {
            boolean master = masters.contains(row.cnpj());
            String label = row.feeder() && master ? "Feeder+Master"
                    : master ? "Master" : row.feeder() ? "Feeder"
                    : row.hasCdaPosition() ? "Principal (diversificado)" : "Principal (sem posicao em cotas)";
            result.add(new Role(row.cnpj(), row.hasCdaPosition(), row.topPercentage(), row.topDestination(),
                    row.feeder(), master, label));
        }
        return result;
    }
}
