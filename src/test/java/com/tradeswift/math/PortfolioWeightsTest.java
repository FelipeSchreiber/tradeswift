package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class PortfolioWeightsTest {
    @Test
    void matchesPythonProjectionAndSoftmax() {
        double[][] inputs = {{.2,.3,.5}, {-5,0,9}, {1,1,1}, {-.2,.7,1.4,-3}, {1000,1001,1002}};
        double[][] projections = {{.2,.3,.5}, {0,0,1}, {1.0/3,1.0/3,1.0/3}, {0,.15,.85,0}, {0,0,1}};
        double[][] probabilities = {
            {.2894331103942646,.31987305633591967,.39069383326981566},
            {8.314254217010471e-7,.00012339447339284438,.9998757741011854},
            {1.0/3,1.0/3,1.0/3},
            {.11801574559174717,.29027189502296835,.5845358145050884,.007176544880195932},
            {.09003057317038046,.24472847105479764,.6652409557748218}
        };
        for (int i = 0; i < inputs.length; i++) {
            assertArrayEquals(projections[i], PortfolioWeights.projectSimplex(inputs[i]), 1e-14);
            assertArrayEquals(probabilities[i], PortfolioWeights.softmax(inputs[i]), 1e-14);
        }
    }

    @Test
    void rejectsNonFiniteAndEmptyInputs() {
        assertThrows(IllegalArgumentException.class, () -> PortfolioWeights.projectSimplex(new double[0]));
        assertThrows(IllegalArgumentException.class, () -> PortfolioWeights.softmax(new double[] {Double.NaN}));
    }
}
