package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class VolatilityModelsTest {
    @Test
    void syntheticMarketShapeMatchesOriginal() {
        assertEquals(.09242626116156999, VolatilityModels.marketVolatility(-.22, 1.0 / 52), 1e-14);
        assertEquals(.12974873734152917, VolatilityModels.marketVolatility(0, .5), 1e-14);
        assertEquals(.29320475842498983, VolatilityModels.marketVolatility(.22, 20), 1e-14);
        assertEquals(.873954179263406, VolatilityModels.marketVolatility(-1, .01), 1e-14);
        assertEquals(.15924, VolatilityModels.marketVolatility(.12, 0), 1e-14);
    }

    @Test
    void sviMatchesOriginalIncludingVarianceFloor() {
        var params = new VolatilityModels.SviParams(.02, .15, -.3, .01, .1);
        assertEquals(.06433911004883902, VolatilityModels.sviTotalVariance(-.2, params), 1e-14);
        assertEquals(.35871746555984424, VolatilityModels.sviImpliedVol(-.2, .5, params), 1e-14);
        assertEquals(.188480273322386, VolatilityModels.sviImpliedVol(0, 1, params), 1e-14);
        assertEquals(.1477436391699755, VolatilityModels.sviImpliedVol(.2, 2, params), 1e-14);
        var negativeVariance = new VolatilityModels.SviParams(-1, 0, 0, 0, .1);
        assertEquals(1e-5, VolatilityModels.sviImpliedVol(0, 1, negativeVariance), 1e-16);
    }

    @Test
    void sabrMatchesOriginalAtAndAwayFromTheMoney() {
        var params = new VolatilityModels.SabrParams(.3, .5, -.3, .6);
        assertEquals(.13059821671984942, VolatilityModels.sabrVol(5.4, 5.4, .5, params), 1e-14);
        assertEquals(.13059821665946372, VolatilityModels.sabrVol(5.4, 5.40000001, .5, params), 1e-14);
        assertEquals(.18847246807146734, VolatilityModels.sabrVol(5.4, 4, 1, params), 1e-14);
        assertEquals(.1340359993061976, VolatilityModels.sabrVol(5.4, 7, 2, params), 1e-14);
        var lognormal = new VolatilityModels.SabrParams(.2, 1, 0, .1);
        assertEquals(.20016666666666666, VolatilityModels.sabrVol(1, 1, 1, lognormal), 1e-14);
    }
}
