package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class LocalVolSurfaceTest {
    @Test
    void decompositionMatchesOriginalAcrossTenorBoundaries() {
        var shortSvi = new VolatilityModels.SviParams(.01, .12, -.3, 0, .1);
        var midSvi = new VolatilityModels.SviParams(.025, .15, -.2, .01, .12);
        var longSvi = new VolatilityModels.SviParams(.055, .18, -.15, .02, .15);
        var surface = new LocalVolSurface(List.of(
                new LocalVolSurface.Slice(2, k -> VolatilityModels.sviTotalVariance(k, longSvi)),
                new LocalVolSurface.Slice(.25, k -> VolatilityModels.sviTotalVariance(k, shortSvi)),
                new LocalVolSurface.Slice(1, k -> VolatilityModels.sviTotalVariance(k, midSvi))),
                5.4, .105, .05);
        double[][] cases = {
            {-.15, .05, .007406661530556787, .3848808005228836, -.027169112533975692,
             .04096325165701964, .148133230611137, -.5502299333219285, .050726678208645036,
             .02048162582850982, .5209783707152265, .2843366230497668, .5332322411949288},
            {0, .5, .029120797289396146, .2413329537771257, -.038152131805522724,
             1.2123368987003447, .02848318915758627, 0, -.012587070477847335,
             .6061684493501723, 1.593581378872325, .017873696025327547, .13369254289348956},
            {.2, 1.3, .06480041978192522, .22326324541967738, .10115987843350993,
             .22768986790433487, .03930704066852937, -.3122198244207253, -.015749427226131003,
             .11384493395216744, .7858756823053111, .05001686851185537, .22364451370837463},
            {.08, 4, .16491977991705264, .20305158206540316, .07969843550031941,
             1.9209805464104335, .04122994497926403, -.03866046173013532, -.009652014449814835,
             .9604902732052167, 1.9121777970252665, .02156177372386844, .14683927854585924}
        };
        for (double[] expected : cases) {
            var d = surface.decompose(expected[0], expected[1]);
            double[] actual = {d.k(), d.time(), d.w(), d.impliedVol(), d.dwdk(), d.d2wdk2(),
                    d.dwdT(), d.termSkew(), d.termQuartic(), d.termCurvature(), d.denominator(),
                    d.localVariance(), d.localVol()};
            for (int i = 0; i < expected.length; i++) {
                assertEquals(expected[i], actual[i], 1e-10, "field " + i);
            }
        }
        assertEquals(.02248749816983884, surface.totalVariance(.08, .25), 1e-14);
        assertEquals(.04373866598417471, surface.totalVariance(.08, 1), 1e-14);
        assertEquals(.08245988995852632, surface.totalVariance(.08, 2), 1e-14);
        assertEquals(.13451675891969994, surface.localVolFromSpot(5.8, .7), 1e-10);
        var negative = new LocalVolSurface(List.of(
                new LocalVolSurface.Slice(.25, k -> -1),
                new LocalVolSurface.Slice(1, k -> -2)), 5.4, .105, .05);
        var floor = negative.decompose(.1, .5);
        assertEquals(1e-8, floor.w());
        assertEquals(1e-6, floor.denominator());
        assertEquals(.01, floor.localVariance(), 1e-14);
    }
}
