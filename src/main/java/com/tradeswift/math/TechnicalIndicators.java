package com.tradeswift.math;

import java.util.Arrays;

/** Pure time-series calculations ported from strategies/indicators/technicals. */
public final class TechnicalIndicators {
    private TechnicalIndicators() {}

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
}
