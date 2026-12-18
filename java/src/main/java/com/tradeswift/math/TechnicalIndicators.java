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
    public record MacdResult(double[] fastEma,double[] slowEma,double[] line,double[] signalLine,double[] histogram) {}
    public record StochasticResult(double[] percentK,double[] percentD,double[] stochasticSignal) {}
    public record CciResult(double[] typicalPrice,double[] cci) {}
    public record AdxResult(double[] plusDi,double[] minusDi,double[] adx,double[] signal) {}
    public record PsarResult(double[] psar,int[] trend,double[] signal) {}
    public record IchimokuResult(double[] tenkan,double[] kijun,double[] senkouA,double[] senkouB,
                                 double[] chikou,double[] s1,double[] s2,double[] s3,double[] score) {}
    public record CarryResult(double[] indicator,double[] signal) {}
    public record TrendStrengthResult(java.util.List<String> columns, double[][] values) {}

    /** Equivalent to etl.transform_data.cut_strategies_threshold.create_signal_column. */
    public static int[] createSignalColumn(double[] values, double threshold) {
        return createSignalColumn(values, threshold, 0.0);
    }

    public static int[] createSignalColumn(double[] values, double threshold, double distanceToZero) {
        if (values == null) throw new IllegalArgumentException("values are required");
        int[] signals = new int[values.length];
        for (int i = 0; i < values.length; i++) {
            if (values[i] > threshold + distanceToZero) signals[i] = 1;
            else if (values[i] < threshold - distanceToZero) signals[i] = -1;
        }
        return signals;
    }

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

    /** MACD using pandas ewm(span=..., adjust=False), including first-value seeding. */
    public static MacdResult macd(double[] close,int shortWindow,int longWindow,int signalWindow) {
        if(close==null||shortWindow<1||longWindow<1||signalWindow<1)throw new IllegalArgumentException("close and spans are required");
        double[] fast=ewm(close,shortWindow),slow=ewm(close,longWindow),line=new double[close.length];
        for(int i=0;i<line.length;i++)line[i]=fast[i]-slow[i];
        double[] signal=ewm(line,signalWindow),histogram=new double[line.length];
        for(int i=0;i<line.length;i++)histogram[i]=line[i]-signal[i];
        return new MacdResult(fast,slow,line,signal,histogram);
    }

    public static int[] macdSignals(double[] histogram) { return crossingSignals(histogram,0); }

    /** Stochastic %K/%D and oscillator signal from stochastic_oscilator.py. */
    public static StochasticResult stochastic(double[] high,double[] low,double[] close,int kWindow,int dWindow) {
        if(high==null||low==null||close==null||high.length!=low.length||high.length!=close.length||kWindow<1||dWindow<1)
            throw new IllegalArgumentException("high, low, close and windows are required");
        double[] k=new double[close.length];Arrays.fill(k,Double.NaN);
        for(int i=kWindow-1;i<close.length;i++) {
            double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
            for(int j=i-kWindow+1;j<=i;j++){min=Math.min(min,low[j]);max=Math.max(max,high[j]);}
            k[i]=(close[i]-min)/(max-min)*100;
        }
        double[] d=rollingMean(k,dWindow),osc=new double[k.length];
        for(int i=0;i<k.length;i++)osc[i]=k[i]>d[i]?100-k[i]:k[i]<d[i]?-k[i]:0;
        return new StochasticResult(k,d,osc);
    }
    public static int[] stochasticSignals(double[] k,double[] d) { return crossSeriesSignals(k,d); }

    /** CCI with the source's rolling mean absolute deviation (not standard deviation). */
    public static CciResult cci(double[] high,double[] low,double[] close,int window) {
        if(high==null||low==null||close==null||high.length!=low.length||high.length!=close.length||window<1)
            throw new IllegalArgumentException("high, low, close and window are required");
        double[] typical=new double[close.length];for(int i=0;i<close.length;i++)typical[i]=(high[i]+low[i]+close[i])/3;
        double[] value=new double[close.length];Arrays.fill(value,Double.NaN);
        for(int i=window-1;i<close.length;i++) {
            double mean=0;for(int j=i-window+1;j<=i;j++)mean+=typical[j]/window;
            double mad=0;for(int j=i-window+1;j<=i;j++)mad+=Math.abs(typical[j]-mean)/window;
            value[i]=(typical[i]-mean)/(.015*mad);
        }
        return new CciResult(typical,value);
    }
    public static int[] cciSignals(double[] cci,double threshold) {
        if(cci==null)throw new IllegalArgumentException("CCI series is required");int[] signal=new int[cci.length];
        for(int i=1;i<cci.length;i++){if(cci[i]>-threshold&&cci[i-1]<=-threshold)signal[i]=1;else if(cci[i]<threshold&&cci[i-1]>=threshold)signal[i]=-1;}return signal;
    }

    /** ADX using rolling sums and means as in average_directional_index.py. */
    public static AdxResult adx(double[] high,double[] low,double[] close,int window) {
        if(high==null||low==null||close==null||high.length!=low.length||high.length!=close.length||window<1)
            throw new IllegalArgumentException("high, low, close and window are required");
        int n=close.length;double[] plus=new double[n],minus=new double[n],tr=new double[n];Arrays.fill(tr,Double.NaN);
        for(int i=1;i<n;i++) {
            double up=high[i]-high[i-1],down=low[i-1]-low[i];
            if(up>down&&up>0)plus[i]=up;if(down>up&&down>0)minus[i]=down;
            tr[i]=Math.max(high[i]-low[i],Math.max(Math.abs(high[i]-close[i-1]),Math.abs(low[i]-close[i-1])));
        }
        double[] st=rollingSum(tr,window),sp=rollingSum(plus,window),sm=rollingSum(minus,window);
        double[] plusDi=new double[n],minusDi=new double[n],dx=new double[n];Arrays.fill(dx,Double.NaN);
        for(int i=0;i<n;i++){plusDi[i]=100*sp[i]/st[i];minusDi[i]=100*sm[i]/st[i];dx[i]=100*Math.abs((plusDi[i]-minusDi[i])/(plusDi[i]+minusDi[i]));}
        double[] adx=rollingMeanMinOne(dx,window),signal=new double[n];for(int i=0;i<n;i++)signal[i]=plusDi[i]>minusDi[i]?adx[i]:-adx[i];
        return new AdxResult(plusDi,minusDi,adx,signal);
    }
    public static int[] adxSignals(double[] plusDi,double[] minusDi,double[] adxSignal,double threshold) {
        if(plusDi==null||minusDi==null||adxSignal==null||plusDi.length!=minusDi.length||plusDi.length!=adxSignal.length)
            throw new IllegalArgumentException("ADX arrays must have equal lengths");
        int[] signal=new int[plusDi.length];for(int i=0;i<signal.length;i++)if(adxSignal[i]>threshold)signal[i]=plusDi[i]>minusDi[i]?1:plusDi[i]<minusDi[i]?-1:0;return signal;
    }

    /** Parabolic SAR and trend using parabolic_sar.calculate_parabolic_sar. */
    public static PsarResult parabolicSar(double[] high,double[] low,double[] close,double step,double maxStep) {
        if(high==null||low==null||close==null||high.length!=low.length||high.length!=close.length||close.length<2)
            throw new IllegalArgumentException("aligned price arrays must contain at least two rows");
        int n=close.length;double[] psar=new double[n],signal=new double[n];int[] trend=new int[n];double af=step,ep;
        if(close[1]>close[0]){trend[0]=1;psar[0]=low[0];ep=high[0];}else{trend[0]=-1;psar[0]=high[0];ep=low[0];}
        for(int i=1;i<n;i++) {
            double priorSar=psar[i-1],priorAf=af,priorEp=ep;int priorTrend=trend[i-1];psar[i]=priorSar+priorAf*(priorEp-priorSar);
            if(priorTrend==1) {
                psar[i]=Math.min(psar[i],Math.min(low[i-1],i>1?low[i-2]:low[i-1]));
                if(low[i]<psar[i]){trend[i]=-1;psar[i]=priorEp;af=step;ep=low[i];}
                else{trend[i]=priorTrend;if(high[i]>priorEp){ep=high[i];af=Math.min(priorAf+step,maxStep);}else{ep=priorEp;af=priorAf;}}
            } else {
                psar[i]=Math.max(psar[i],Math.max(high[i-1],i>1?high[i-2]:high[i-1]));
                if(high[i]>psar[i]){trend[i]=1;psar[i]=priorEp;af=step;ep=high[i];}
                else{trend[i]=priorTrend;if(low[i]<priorEp){ep=low[i];af=Math.min(priorAf+step,maxStep);}else{ep=priorEp;af=priorAf;}}
            }
        }
        for(int i=0;i<n;i++)signal[i]=trend[i]==1?high[i]/psar[i]-1:low[i]/psar[i]-1;
        return new PsarResult(psar,trend,signal);
    }
    public static int[] psarSignals(double[] close,double[] psar) {
        if(close==null||psar==null||close.length!=psar.length)throw new IllegalArgumentException("price and PSAR arrays must have equal lengths");
        int[] signal=new int[close.length];for(int i=0;i<signal.length;i++)signal[i]=close[i]>psar[i]?1:close[i]<psar[i]?-1:0;return signal;
    }

    /** Ichimoku lines and component score with the source's 26-row forward/back shifts. */
    public static IchimokuResult ichimoku(double[] high,double[] low,double[] close) {
        if(high==null||low==null||close==null||high.length!=low.length||high.length!=close.length)
            throw new IllegalArgumentException("high, low and close arrays must have equal lengths");
        int n=close.length;double[] tenkan=midpoint(high,low,9),kijun=midpoint(high,low,26),rawA=new double[n],rawB=midpoint(high,low,52);
        for(int i=0;i<n;i++)rawA[i]=(tenkan[i]+kijun[i])/2;
        double[] spanA=shift(rawA,26),spanB=shift(rawB,26),chikou=shift(close,-26),s1=new double[n],s2=new double[n],s3=new double[n],score=new double[n];
        Arrays.fill(s2,Double.NaN);Arrays.fill(s3,Double.NaN);
        double[] laggedClose=shift(close,26);
        for(int i=0;i<n;i++) {
            if(close[i]>spanA[i])s1[i]=close[i]/spanA[i]-1;
            if(close[i]<spanB[i])s1[i]=close[i]/spanB[i]-1;
            s2[i]=tenkan[i]/kijun[i]-1;s3[i]=chikou[i]/laggedClose[i]-1;score[i]=s1[i]+s2[i]+s3[i];
        }
        return new IchimokuResult(tenkan,kijun,spanA,spanB,chikou,s1,s2,s3,score);
    }
    public static int[] ichimokuSignals(double[] close,double[] senkouA,double[] senkouB) {
        if(close==null||senkouA==null||senkouB==null||close.length!=senkouA.length||close.length!=senkouB.length)
            throw new IllegalArgumentException("close and Ichimoku arrays must have equal lengths");
        int[] signal=new int[close.length];for(int i=0;i<signal.length;i++)if(close[i]>senkouA[i]&&close[i]>senkouB[i])signal[i]=1;else if(close[i]<senkouA[i]&&close[i]<senkouB[i])signal[i]=-1;return signal;
    }

    /** Carry signal: CDI divided by EWMA volatility, then scaled by one quarter. */
    public static CarryResult carrySignal(double[] cdi,double[] volatility) {
        if(cdi==null||volatility==null||cdi.length!=volatility.length)throw new IllegalArgumentException("carry arrays must have equal lengths");
        double[] indicator=new double[cdi.length],signal=new double[cdi.length];
        for(int i=0;i<cdi.length;i++){indicator[i]=cdi[i]/volatility[i];signal[i]=indicator[i]/4;}
        return new CarryResult(indicator,signal);
    }

    /**
     * Mean sign of price changes over lags 1..window, matching
     * data.processors.funds._utils.generate_trend_strength.
     * Rows with no valid lag comparison remain NaN.
     */
    public static TrendStrengthResult trendStrength(double[][] closePrices,
                                                    java.util.List<String> columns,
                                                    int window) {
        if (closePrices == null || columns == null || window < 1)
            throw new IllegalArgumentException("close prices, columns, and positive window are required");
        int width = columns.size();
        for (double[] row : closePrices) {
            if (row == null || row.length != width)
                throw new IllegalArgumentException("close prices must be rectangular and align with columns");
        }
        java.util.List<String> outputColumns = columns.stream().map(c -> c + ".trend_strength").toList();
        double[][] values = new double[closePrices.length][width];
        for (double[] row : values) Arrays.fill(row, Double.NaN);
        for (int row = 0; row < closePrices.length; row++) {
            for (int col = 0; col < width; col++) {
                double signSum = 0;
                int count = 0;
                for (int lag = 1; lag <= window && lag <= row; lag++) {
                    double current = closePrices[row][col];
                    double previous = closePrices[row - lag][col];
                    if (Double.isNaN(current) || Double.isNaN(previous)) continue;
                    double difference = current - previous;
                    if (Double.isNaN(difference)) continue;
                    signSum += Math.signum(difference);
                    count++;
                }
                if (count > 0) values[row][col] = signSum / count;
            }
        }
        return new TrendStrengthResult(outputColumns, values);
    }

    /** Full-window rolling mode; ties choose the smallest value as scipy.stats.mode does. */
    public static double[] movingMode(double[] values,int window) {
        if(values==null||window<1)throw new IllegalArgumentException("values and window are required");
        double[] result=new double[values.length];Arrays.fill(result,Double.NaN);
        for(int i=window-1;i<values.length;i++) {
            double[] sample=Arrays.copyOfRange(values,i-window+1,i+1);Arrays.sort(sample);
            if(Arrays.stream(sample).anyMatch(Double::isNaN))continue;
            double best=sample[0];int bestCount=0;
            for(int j=0;j<sample.length;){int next=j+1;while(next<sample.length&&Double.compare(sample[j],sample[next])==0)next++;int count=next-j;if(count>bestCount){bestCount=count;best=sample[j];}j=next;}
            result[i]=best;
        }
        return result;
    }

    /** EWMA price correlation from correlation.calculate_ewma_correlation. */
    public static double[] ewmaCorrelation(double[] close1,double[] close2,int span) {
        if(close1==null||close2==null||close1.length!=close2.length||span<1)
            throw new IllegalArgumentException("aligned close arrays and positive span are required");
        double[] volatility1=EwmaVolatility.calculate(close1,span),volatility2=EwmaVolatility.calculate(close2,span);
        double alpha=2.0/(span+1),decay=1-alpha;double[] covariance=new double[close1.length],correlation=new double[close1.length];
        for(int i=1;i<close1.length;i++) {
            double r1=Math.log(close1[i]/close1[i-1]),r2=Math.log(close2[i]/close2[i-1]);
            covariance[i]=decay*covariance[i-1]+alpha*r1*r2;
        }
        for(int i=0;i<correlation.length;i++) {
            double denominator=volatility1[i]*volatility2[i];double value=covariance[i]/denominator;
            correlation[i]=Double.isNaN(value)?0:value;
        }
        return correlation;
    }

    /** Daily outer-product EWMA covariance states from correlation.ewma_cov_matrix. */
    public static double[][][] ewmaCovarianceSequence(double[][] returns,double lambda) {
        if(returns==null)throw new IllegalArgumentException("returns must not be null");
        int assets=returns.length==0?0:returns[0].length;
        for(double[] row:returns)if(row==null||row.length!=assets)throw new IllegalArgumentException("returns must be rectangular");
        double[][] covariance=new double[assets][assets];double[][][] states=new double[returns.length][assets][assets];
        for(int t=0;t<returns.length;t++) {
            double[] row=returns[t].clone();for(int i=0;i<row.length;i++)if(Double.isNaN(row[i]))row[i]=0;
            for(int i=0;i<assets;i++)for(int j=0;j<assets;j++)covariance[i][j]=lambda*covariance[i][j]+(1-lambda)*row[i]*row[j];
            for(int i=0;i<assets;i++)states[t][i]=covariance[i].clone();
        }
        return states;
    }

    /** Convert covariance matrix to correlation and force diagonal values to one. */
    public static double[][] covarianceToCorrelation(double[][] covariance) {
        if(covariance==null)throw new IllegalArgumentException("covariance must not be null");
        int n=covariance.length;for(double[] row:covariance)if(row==null||row.length!=n)throw new IllegalArgumentException("covariance must be square");
        double[] std=new double[n];for(int i=0;i<n;i++)std[i]=Math.sqrt(covariance[i][i]);
        double[][] correlation=new double[n][n];
        for(int i=0;i<n;i++)for(int j=0;j<n;j++)correlation[i][j]=covariance[i][j]/(std[i]*std[j]);
        for(int i=0;i<n;i++)correlation[i][i]=1;
        return correlation;
    }

    /** Final pandas-compatible `ewm(span=span, adjust=False).cov()` matrix. */
    public static double[][] ewmaVarianceCovariance(double[][] values, int span) {
        if (values == null || values.length == 0 || span < 1)
            throw new IllegalArgumentException("non-empty observations and positive span are required");
        int columns = values[0] == null ? -1 : values[0].length;
        if (columns < 1) throw new IllegalArgumentException("at least one column is required");
        for (double[] row : values)
            if (row == null || row.length != columns)
                throw new IllegalArgumentException("observations must be rectangular");
        double[][] covariance = new double[columns][columns];
        for (int i = 0; i < columns; i++) for (int j = i; j < columns; j++) {
            double value = ewmaCovariance(values, i, j, span);
            covariance[i][j] = value;
            covariance[j][i] = value;
        }
        return covariance;
    }

    private static double ewmaCovariance(double[][] values, int left, int right, int span) {
        double alpha = 2.0 / (span + 1.0), decay = 1.0 - alpha;
        double newWeight = alpha, sumWeight = 1, sumSquaredWeight = 1, oldWeight = 1, covariance = 0;
        double meanLeft = values[0][left], meanRight = values[0][right];
        boolean observed = !Double.isNaN(meanLeft) && !Double.isNaN(meanRight);
        if (!observed) meanLeft = meanRight = Double.NaN;
        for (int row = 1; row < values.length; row++) {
            double x = values[row][left], y = values[row][right];
            observed = !Double.isNaN(x) && !Double.isNaN(y);
            if (!Double.isNaN(meanLeft)) {
                sumWeight *= decay;
                sumSquaredWeight *= decay * decay;
                oldWeight *= decay;
                if (observed) {
                    double oldMeanLeft = meanLeft, oldMeanRight = meanRight;
                    if (meanLeft != x) meanLeft = (oldWeight * oldMeanLeft + newWeight * x) / (oldWeight + newWeight);
                    if (meanRight != y) meanRight = (oldWeight * oldMeanRight + newWeight * y) / (oldWeight + newWeight);
                    covariance = (oldWeight * (covariance + (oldMeanLeft - meanLeft) * (oldMeanRight - meanRight))
                            + newWeight * (x - meanLeft) * (y - meanRight)) / (oldWeight + newWeight);
                    sumWeight += newWeight;
                    sumSquaredWeight += newWeight * newWeight;
                    oldWeight += newWeight;
                    // The Python workflow uses adjust=False.
                    sumWeight /= oldWeight;
                    sumSquaredWeight /= oldWeight * oldWeight;
                    oldWeight = 1;
                }
            } else if (observed) {
                meanLeft = x;
                meanRight = y;
            }
        }
        double denominator = sumWeight * sumWeight - sumSquaredWeight;
        return denominator > 0 ? (sumWeight * sumWeight / denominator) * covariance : Double.NaN;
    }

    private static double[] rollingMean(double[] values,int window) {
        double[] result=new double[values.length];Arrays.fill(result,Double.NaN);
        for(int i=window-1;i<values.length;i++){double sum=0;for(int j=i-window+1;j<=i;j++)sum+=values[j]/window;result[i]=sum;}
        return result;
    }
    private static double[] rollingMeanMinOne(double[] values,int window) {
        double[] result=new double[values.length];Arrays.fill(result,Double.NaN);
        for(int i=0;i<values.length;i++){double sum=0;int count=0;for(int j=Math.max(0,i-window+1);j<=i;j++)if(!Double.isNaN(values[j])){sum+=values[j];count++;}if(count>0)result[i]=sum/count;}
        return result;
    }
    private static double[] rollingSum(double[] values,int window) {
        double[] result=new double[values.length];Arrays.fill(result,Double.NaN);
        for(int i=0;i<values.length;i++){double sum=0;int count=0;for(int j=Math.max(0,i-window+1);j<=i;j++)if(!Double.isNaN(values[j])){sum+=values[j];count++;}if(count>0)result[i]=sum;}
        return result;
    }
    private static double[] midpoint(double[] high,double[] low,int window) {
        double[] result=new double[high.length];Arrays.fill(result,Double.NaN);
        for(int i=window-1;i<high.length;i++){double max=Double.NEGATIVE_INFINITY,min=Double.POSITIVE_INFINITY;for(int j=i-window+1;j<=i;j++){max=Math.max(max,high[j]);min=Math.min(min,low[j]);}result[i]=(max+min)/2;}
        return result;
    }
    private static double[] shift(double[] values,int periods) {
        double[] result=new double[values.length];Arrays.fill(result,Double.NaN);
        for(int i=0;i<values.length;i++){int source=i-periods;if(source>=0&&source<values.length)result[i]=values[source];}
        return result;
    }
    private static double[] ewm(double[] values,int span) {
        double alpha=2.0/(span+1),factor=1-alpha,oldWeight=1,mean=Double.NaN;
        double[] result=new double[values.length];Arrays.fill(result,Double.NaN);
        for(int i=0;i<values.length;i++) {
            double value=values[i];
            if(Double.isNaN(mean)){if(!Double.isNaN(value)){mean=value;result[i]=mean;}continue;}
            oldWeight*=factor;
            if(!Double.isNaN(value)){mean=(oldWeight*mean+alpha*value)/(oldWeight+alpha);oldWeight=1;result[i]=mean;}
        }
        return result;
    }
    private static int[] crossingSignals(double[] values,double zero) {
        if(values==null)throw new IllegalArgumentException("series is required");int[] result=new int[values.length];
        for(int i=1;i<values.length;i++){if(values[i]>zero&&values[i-1]<=zero)result[i]=1;else if(values[i]<zero&&values[i-1]>=zero)result[i]=-1;}return result;
    }
    private static int[] crossSeriesSignals(double[] left,double[] right) {
        if(left==null||right==null||left.length!=right.length)throw new IllegalArgumentException("series lengths must match");int[] result=new int[left.length];
        for(int i=1;i<left.length;i++){if(left[i]>right[i]&&left[i-1]<=right[i-1])result[i]=1;else if(left[i]<right[i]&&left[i-1]>=right[i-1])result[i]=-1;}return result;
    }
    private static double[] band(double[] mean,double[] std,double multiple) {
        double[] result=new double[mean.length];for(int i=0;i<mean.length;i++)result[i]=mean[i]+std[i]*multiple;return result;
    }
}
