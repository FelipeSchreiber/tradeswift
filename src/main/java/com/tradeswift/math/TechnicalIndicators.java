package com.tradeswift.math;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Pure time-series calculations ported from strategies/indicators/technicals. */
public final class TechnicalIndicators {
    private TechnicalIndicators() {}
    public record Band(double[] upper, double[] lower) {}
    public record BollingerResult(double[] middle, double[] rollingStd, double[] upper,
                                  double[] lower, double[] bbSignal, Map<Double,Band> bands) {}
    public record MovingAverageResult(double[] fast, double[] slow, double[] difference) {}

    /** Rolling-simple-average RSI matching rsi_signal.calculate_rsi. */
    public static double[] rsi(double[] close, int window) {
        if (close == null || window < 1) throw new IllegalArgumentException("close and window are required");
        double[] gain=new double[close.length],loss=new double[close.length],out=new double[close.length];
        Arrays.fill(out,Double.NaN);
        // pandas diff() is NaN on row zero; where(condition, 0) turns it into zero.
        for(int i=1;i<close.length;i++) {
            double delta=close[i]-close[i-1];
            if(delta>0) gain[i]=delta; else if(delta<0) loss[i]=-delta;
        }
        for(int i=window-1;i<close.length;i++) {
            double averageGain=0,averageLoss=0;
            for(int j=i-window+1;j<=i;j++){averageGain+=gain[j]/window;averageLoss+=loss[j]/window;}
            double relativeStrength=averageGain/averageLoss;
            out[i]=100-100/(1+relativeStrength);
        }
        return out;
    }

    /** Emits +1 when RSI crosses upward through low, -1 on a downward high crossing. */
    public static int[] rsiSignals(double[] rsi, double lowThreshold, double highThreshold) {
        if(rsi==null)throw new IllegalArgumentException("RSI series is required");
        int[] signal=new int[rsi.length];
        for(int i=1;i<rsi.length;i++) {
            if(rsi[i]<lowThreshold && rsi[i-1]>=lowThreshold)signal[i]=1;
            else if(rsi[i]>highThreshold && rsi[i-1]<=highThreshold)signal[i]=-1;
        }
        return signal;
    }

    /** Bollinger columns from bollinger_bands.calculate_bollinger_bands (sample std, ddof=1). */
    public static BollingerResult bollinger(double[] close,int window,double numStd) {
        if(close==null||window<1)throw new IllegalArgumentException("close and window are required");
        double[] middle=new double[close.length],std=new double[close.length],signal=new double[close.length];
        Arrays.fill(middle,Double.NaN);Arrays.fill(std,Double.NaN);Arrays.fill(signal,Double.NaN);
        for(int i=window-1;i<close.length;i++) {
            double mean=0;for(int j=i-window+1;j<=i;j++)mean+=close[j]/window;middle[i]=mean;
            double ss=0;for(int j=i-window+1;j<=i;j++){double d=close[j]-mean;ss+=d*d;}
            std[i]=window>1?Math.sqrt(ss/(window-1)):Double.NaN;
            double width=std[i]*numStd;signal[i]=(close[i]-mean)/width;
        }
        double[] upper=band(middle,std,numStd),lower=band(middle,std,-numStd);
        Map<Double,Band> levels=new LinkedHashMap<>();
        for(double level:new double[]{.5,1,1.5,2.5,numStd})levels.put(level,new Band(band(middle,std,level),band(middle,std,-level)));
        return new BollingerResult(middle,std,upper,lower,signal,Map.copyOf(levels));
    }

    /** Bollinger buy/sell flags compare close directly with the outer bands. */
    public static int[] bollingerSignals(double[] close,double[] upper,double[] lower) {
        if(close==null||upper==null||lower==null||close.length!=upper.length||close.length!=lower.length)
            throw new IllegalArgumentException("close and band arrays must have equal lengths");
        int[] signal=new int[close.length];
        for(int i=0;i<signal.length;i++){if(close[i]<lower[i])signal[i]=1;else if(close[i]>upper[i])signal[i]=-1;}
        return signal;
    }

    /** The two moving-average calculations used by moving_average_cross.py. */
    public static MovingAverageResult movingAverage(double[] close,int fastWindow,int slowWindow) {
        if(close==null||fastWindow<1||slowWindow<1)throw new IllegalArgumentException("close and windows are required");
        double[] fast=rollingMean(close,fastWindow),slow=rollingMean(close,slowWindow),difference=new double[close.length];
        for(int i=0;i<close.length;i++)difference[i]=fast[i]-slow[i];
        return new MovingAverageResult(fast,slow,difference);
    }

    /** The source's crossover generation is currently disabled and emits only zeros. */
    public static int[] movingAverageSignals(int size) {
        if(size<0)throw new IllegalArgumentException("size must be non-negative");return new int[size];
    }

    private static double[] rollingMean(double[] values,int window) {
        double[] result=new double[values.length];Arrays.fill(result,Double.NaN);
        for(int i=window-1;i<values.length;i++){double sum=0;for(int j=i-window+1;j<=i;j++)sum+=values[j]/window;result[i]=sum;}
        return result;
    }
    private static double[] band(double[] mean,double[] std,double multiple) {
        double[] result=new double[mean.length];for(int i=0;i<mean.length;i++)result[i]=mean[i]+std[i]*multiple;return result;
    }
}
