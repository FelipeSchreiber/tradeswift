package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void boundedFitsRecoverPythonSciPyReferenceSlice() {
        double[] k={-.2,-.1,0,.1,.2}, iv={.32,.24,.20,.22,.29};
        var svi=VolatilityModels.fitSviSlice(k,iv,.5);
        assertTrue(svi.params().a()>=-1 && svi.params().a()<=1);
        assertEquals(.00045157252968759643,svi.rmse(),1e-5);
        double[] strikes=java.util.Arrays.stream(k).map(x->5.4*Math.exp(x)).toArray();
        var sabr=VolatilityModels.fitSabrSlice(5.4,strikes,iv,.5,.5);
        assertEquals(.3799886754887819,sabr.params().alpha(),1e-5);
        assertEquals(-.0616366977079813,sabr.params().rho(),1e-5);
        assertEquals(2.1517430485196365,sabr.params().nu(),1e-4);
        assertEquals(.004502284765169361,sabr.rmse(),1e-6);
    }

    @Test
    void longDatedSmileReachesBothUpperBounds() {
        // src/svi.py with the seed 42 10Y smile.
        var fit = VolatilityModels.fitSviSlice(
                new double[]{-.22,-.165,-.11,-.05499999999999999,0,.05500000000000002,.11000000000000001,.165,.22},
                new double[]{.2018363347681935,.20509497782331776,.20835690057734466,.21377981074762437,
                        .2200505118049043,.22240633596283685,.2276154183511276,.23442665983955396,.2477613001948652},10);
        assertEquals(5, fit.params().b(), 1e-5);
        assertEquals(.999, fit.params().rho(), 1e-7);
        assertEquals(.5043098316038671, fit.params().m(), 1e-5);
        assertEquals(.0014720606700046786, fit.rmse(), 1e-8);
        assertEquals(.25278974096364304, VolatilityModels.sviImpliedVol(.25, 10, fit.params()), 1e-7);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> VolatilityModels.fitSviSlice(new double[]{0}, new double[]{2}, 1));
    }

    @Test
    void sabrStartsFromMedianWhenStrikesAreAboveForward() {
        var fit = VolatilityModels.fitSabrSlice(5, new double[]{5.1,5.3,5.5,5.7,5.9},
                new double[]{.22,.19,.17,.16,.16}, .5, .7);
        assertEquals(.39215260432165416, fit.params().alpha(), 1e-6);
        assertEquals(1.9298055664411418, fit.params().nu(), 1e-5);
        assertEquals(-.8046459535349328, fit.params().rho(), 1e-6);
    }

    @Test
    void fitsSviSurfaceByTenorAfterSortingMoneyness() {
        var points=java.util.List.of(
                new VolatilityModels.SurfacePoint("1Y",.5,.2,.29),
                new VolatilityModels.SurfacePoint("6M",.5,0,.20),
                new VolatilityModels.SurfacePoint("1Y",.5,-.2,.32),
                new VolatilityModels.SurfacePoint("1Y",.5,0,.20),
                new VolatilityModels.SurfacePoint("1Y",.5,-.1,.24),
                new VolatilityModels.SurfacePoint("1Y",.5,.1,.22));
        var fitted=VolatilityModels.fitSviSurface(points);
        assertEquals(java.util.List.of("1Y","6M"),java.util.List.copyOf(fitted.keySet()));
        assertTrue(fitted.get("1Y").b()>0);
    }
}
