package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TechnicalIndicatorsTest {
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
}
