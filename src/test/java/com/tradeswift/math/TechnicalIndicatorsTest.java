package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class TechnicalIndicatorsTest {
    @Test void thresholdSignalsUseStrictBoundsAndZeroForMissingValues() {
        double[] values={47,48,49,50,51,52,53,Double.NaN};
        assertArrayEquals(new int[]{-1,0,0,0,0,0,1,0},
                TechnicalIndicators.createSignalColumn(values,50,2));
    }

    @Test void rsiMatchesPandasRollingMeanAndCrossingSignals() {
        double[] close={10,9,8,7,6,7,8,9,10,9,8,7,8,9,10};
        double[] actual=TechnicalIndicators.rsi(close,3);
        double[] expected={Double.NaN,Double.NaN,0,0,0,100.0/3,200.0/3,100,100,200.0/3,100.0/3,0,100.0/3,200.0/3,100};
        assertEquals(expected.length,actual.length);
        for(int i=0;i<actual.length;i++)if(Double.isNaN(expected[i]))assertTrue(Double.isNaN(actual[i]));else assertEquals(expected[i],actual[i],1e-12);
        assertArrayEquals(new int[]{0,0,0,0,0,0,0,-1,0,0,0,1,0,0,-1},TechnicalIndicators.rsiSignals(actual,30,70));
    }
    @Test void flatPricesKeepUndefinedRsiUntilWindowIsPopulated() {
        double[] values=TechnicalIndicators.rsi(new double[]{1,1,1,1,1},3);
        assertTrue(Double.isNaN(values[0]));assertTrue(Double.isNaN(values[1]));
        assertTrue(Double.isNaN(values[2]));assertTrue(Double.isNaN(values[4]));
    }
    @Test void bollingerAndMovingAveragesMatchPandasRollingStatistics() {
        double[] close={10,9,8,7,6,7,8,9,10,9};
        var bands=TechnicalIndicators.bollinger(close,3,2);
        assertTrue(Double.isNaN(bands.middle()[0]));
        assertEquals(9,bands.middle()[2],1e-12);assertEquals(1,bands.rollingStd()[2],1e-12);
        assertEquals(11,bands.upper()[2],1e-12);assertEquals(7,bands.lower()[2],1e-12);
        assertEquals(-.5,bands.bbSignal()[2],1e-12);
        assertArrayEquals(new int[]{0,0,1,1,1,-1,-1,-1,-1,1},
                TechnicalIndicators.bollingerSignals(close,TechnicalIndicators.bollinger(close,3,.5).upper(),TechnicalIndicators.bollinger(close,3,.5).lower()));
        var average=TechnicalIndicators.movingAverage(close,2,3);
        assertEquals(9.5,average.fast()[1],1e-12);assertEquals(9,average.slow()[2],1e-12);
        assertEquals(-.5,average.difference()[2],1e-12);
        assertArrayEquals(new int[close.length],TechnicalIndicators.movingAverageSignals(close.length));
    }
    @Test void macdStochasticAndCciMatchPandasFixtures() {
        double[] close={10,9,8,7,6,7,8,9,10,9,8,7,8,9,10};
        var macd=TechnicalIndicators.macd(close,3,5,2);
        assertEquals(6.9375,macd.fastEma()[4],1e-12);
        assertEquals(-.5941358024691368,macd.signalLine()[4],1e-12);
        assertEquals(.05319787379972574,macd.histogram()[5],1e-12);
        assertArrayEquals(new int[]{0,-1,0,0,0,1,0,0,0,-1,0,0,1,0,0},TechnicalIndicators.macdSignals(macd.histogram()));
        double[] high=java.util.Arrays.stream(close).map(x->x+1).toArray();
        double[] low=java.util.Arrays.stream(close).map(x->x-1).toArray();
        var stochastic=TechnicalIndicators.stochastic(high,low,close,3,2);
        assertEquals(25,stochastic.percentK()[2],1e-12);assertEquals(45.83333333333333,stochastic.percentD()[5],1e-12);
        assertEquals(33.33333333333334,stochastic.stochasticSignal()[5],1e-12);
        assertArrayEquals(new int[]{0,0,0,0,0,1,0,0,0,-1,0,0,1,0,0},TechnicalIndicators.stochasticSignals(stochastic.percentK(),stochastic.percentD()));
        var cci=TechnicalIndicators.cci(high,low,close,3);
        assertEquals(-100,cci.cci()[2],1e-10);assertEquals(50,cci.cci()[5],1e-10);
        assertArrayEquals(new int[]{0,0,0,0,0,1,0,0,0,-1,0,0,1,0,0},TechnicalIndicators.cciSignals(cci.cci(),100));
    }
    @Test void adxAndParabolicSarMatchSourceAlgorithms() {
        double[] close={10,9,8,7,6,7,8,9,10,9,8,7,8,9,10};
        double[] high=java.util.Arrays.stream(close).map(x->x+1).toArray();
        double[] low=java.util.Arrays.stream(close).map(x->x-1).toArray();
        var adx=TechnicalIndicators.adx(high,low,close,3);
        assertTrue(Double.isNaN(adx.adx()[0]));
        assertEquals(50,adx.minusDi()[1],1e-12);assertEquals(77.77777777777779,adx.adx()[5],1e-12);
        assertEquals(-77.77777777777779,adx.signal()[5],1e-12);
        assertArrayEquals(new int[]{0,0,0,0,0,0,1,1,1,1,0,0,0,1,1},TechnicalIndicators.adxSignals(adx.plusDi(),adx.minusDi(),adx.signal(),20));
        var psar=TechnicalIndicators.parabolicSar(high,low,close,.02,.2);
        assertEquals(11,psar.psar()[0],1e-12);assertEquals(10.76,psar.psar()[3],1e-12);
        assertEquals(5,psar.psar()[7],1e-12);assertEquals(6.2,psar.psar()[14],1e-12);
        assertEquals(-1,psar.trend()[6]);assertEquals(1,psar.trend()[7]);
        assertEquals(1,psar.signal()[7],1e-12);
        assertArrayEquals(new int[]{-1,-1,-1,-1,-1,-1,-1,1,1,1,1,1,1,1,1},TechnicalIndicators.psarSignals(close,psar.psar()));
    }
    @Test void ichimokuLinesShiftsAndSignalsMatchPandas() {
        double[] close=new double[100],high=new double[100],low=new double[100];
        for(int i=0;i<close.length;i++){close[i]=i+1;high[i]=close[i]+1;low[i]=close[i]-1;}
        var result=TechnicalIndicators.ichimoku(high,low,close);
        assertEquals(5,result.tenkan()[8],1e-12);assertEquals(13.5,result.kijun()[25],1e-12);
        assertEquals(17.75,result.senkouA()[51],1e-12);assertEquals(26.5,result.senkouB()[77],1e-12);
        assertEquals(53,result.chikou()[26],1e-12);assertEquals(52.58620689655172,result.score()[26],1e-12);
        int[] signal=TechnicalIndicators.ichimokuSignals(close,result.senkouA(),result.senkouB());
        for(int i=0;i<77;i++)assertEquals(0,signal[i]);for(int i=77;i<100;i++)assertEquals(1,signal[i]);
    }
    @Test void carryRatioAndMovingModeMatchSourceFormulas() {
        var carry=TechnicalIndicators.carrySignal(new double[]{.04,.02},new double[]{.02,0});
        assertEquals(2,carry.indicator()[0],1e-12);assertEquals(.5,carry.signal()[0],1e-12);
        assertTrue(Double.isInfinite(carry.signal()[1]));
        double[] mode=TechnicalIndicators.movingMode(new double[]{1,2,2,3,3,2,1},3);
        assertTrue(Double.isNaN(mode[0])&&Double.isNaN(mode[1]));
        assertArrayEquals(new double[]{2,2,3,3,1},java.util.Arrays.copyOfRange(mode,2,7),1e-12);
        assertEquals(2,TechnicalIndicators.movingMode(new double[]{4,2,4,2},4)[3],1e-12);
    }
    @Test void ewmaCorrelationMatchesPythonReference() {
        double[] c1={100,101,99,103,102,105},c2={50,49,51,52,51,54};
        double[] actual=TechnicalIndicators.ewmaCorrelation(c1,c2,3);
        double[] expected={0,0,-.499445301140294,.18680734528666568,.20508805779710698,.8700078034130739};
        assertArrayEquals(expected,actual,1e-12);
    }
    @Test void ewmaCovarianceAndCorrelationMatricesMatchPython() {
        double[][] returns={{.1,.2},{-.05,.03},{.02,-.04}};
        double[][][] states=TechnicalIndicators.ewmaCovarianceSequence(returns,.5);
        assertEquals(.005,states[0][0][0],1e-15);assertEquals(.00425,states[1][0][1],1e-15);
        assertEquals(.002075,states[2][0][0],1e-15);assertEquals(.001725,states[2][0][1],1e-15);
        double[][] corr=TechnicalIndicators.covarianceToCorrelation(states[2]);
        assertEquals(1,corr[0][0],0);assertEquals(.4878670903589642,corr[0][1],1e-12);
    }

    @Test void pandasAdjustFalseEwmaCovarianceMatchesPythonWithMissingObservations() {
        double n = Double.NaN;
        double[][] data = {{1,2,3},{2,1,n},{4,5,2},{3,6,4}};
        double[][] actual = TechnicalIndicators.ewmaVarianceCovariance(data, 2);
        double[][] expected = {
                {.8791208791208796, 1.0, -.7596153846153845},
                {1.0, 4.241758241758243, .9903846153846159},
                {-.7596153846153845, .9903846153846159, 1.7115384615384615}
        };
        for (int i=0;i<3;i++) for(int j=0;j<3;j++) assertEquals(expected[i][j],actual[i][j],1e-12);
        double[][] spanThree = TechnicalIndicators.ewmaVarianceCovariance(data, 3);
        assertEquals(1.3095238095238095, spanThree[0][0], 1e-12);
        assertEquals(1.8333333333333333, spanThree[0][1], 1e-12);
        double[][] leadingMissing = {{n,2},{1,3},{2,n},{4,5}};
        double[][] leading = TechnicalIndicators.ewmaVarianceCovariance(leadingMissing, 2);
        assertEquals(2.6, leading[0][0], 1e-12);
        assertEquals(3.0, leading[0][1], 1e-12);
        assertEquals(2.75, leading[1][1], 1e-12);
        assertTrue(Double.isNaN(TechnicalIndicators.ewmaVarianceCovariance(data, 1)[0][0]));
    }

    @Test void trendStrengthMatchesLagSignAverageAndMissingDataRules() {
        double n = Double.NaN;
        var result = TechnicalIndicators.trendStrength(
                new double[][]{{1,5},{2,5},{1,3},{1,4},{n,6},{2,8}},
                List.of("close", "other"), 2);
        assertEquals(List.of("close.trend_strength", "other.trend_strength"), result.columns());
        double[][] expected = {{n,n},{1,0},{-.5,-1},{-.5,0},{n,1},{1,1}};
        for (int row=0; row<expected.length; row++) for (int col=0; col<2; col++) {
            if (Double.isNaN(expected[row][col])) assertTrue(Double.isNaN(result.values()[row][col]));
            else assertEquals(expected[row][col], result.values()[row][col], 1e-12);
        }
    }
}
