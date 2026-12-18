package com.tradeswift.funds;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Numeric workflows from etl/get_or_generate_data/index_of_hedge_funds.py. */
public final class HedgeFundIndex {
    public record NavInput(String fund, String date, Double quota) {}
    public record NavReturn(String fund, String date, Double quota, double navReturns) {}
    public record FundReturn(String fund, String date, Double quota, Double dailyReturns,
                             Double squaredReturns, Double ewmaVolatility) {}
    public record IndexReturn(String date, double value) {}
    public record EquityPoint(String date, double returns, double equityCurve) {}
    private HedgeFundIndex() {}

    /** Groupwise pct_change().fillna(0), preserving the input row order. */
    public static List<NavReturn> calculateNavReturns(List<NavInput> rows) {
        Map<String,Double> previous=new HashMap<>();List<NavReturn> out=new ArrayList<>(rows.size());
        for(var row:rows){Double prior=previous.get(row.fund());double value=0;
            if(row.quota()!=null&&Double.isFinite(row.quota())&&prior!=null&&Double.isFinite(prior)&&prior!=0)value=row.quota()/prior-1;
            out.add(new NavReturn(row.fund(),row.date(),row.quota(),value));
            if(row.quota()!=null&&Double.isFinite(row.quota()))previous.put(row.fund(),row.quota());
        }
        return out;
    }

    /** Sorted groupwise returns and sqrt(adjust=True EWM(mean(return²))). */
    public static List<FundReturn> calculateEwmaVolatility(List<NavInput> input,double lambda){
        if(!(lambda>0&&lambda<1))throw new IllegalArgumentException("lambda_value must be between zero and one");
        List<NavInput> rows=new ArrayList<>(input);rows.sort(Comparator.comparing(NavInput::fund).thenComparing(NavInput::date));
        List<FundReturn> out=new ArrayList<>(rows.size());String fund=null;Double previous=null;double numerator=0,denominator=0,decay=lambda;
        for(var row:rows){if(!row.fund().equals(fund)){fund=row.fund();previous=null;numerator=0;denominator=0;}
            Double daily=null;if(row.quota()!=null&&Double.isFinite(row.quota())){
                if(previous!=null&&previous!=0)daily=row.quota()/previous-1;
                previous=row.quota();
            }else if(previous!=null)daily=0.0;
            Double squared=daily==null?null:daily*daily;
            numerator*=decay;denominator*=decay;if(squared!=null){numerator+=squared;denominator+=1;}
            Double volatility=denominator==0?null:Math.sqrt(Math.max(0,numerator/denominator));
            out.add(new FundReturn(row.fund(),row.date(),row.quota(),daily,squared,volatility));
        }
        return out;
    }

    /** Daily inverse-EWMA-volatility weighted return; rows with missing inputs are omitted. */
    public static List<IndexReturn> createRiskParityIndex(List<FundReturn> rows){
        TreeMap<String,List<FundReturn>> dates=new TreeMap<>();for(var row:rows)if(finitePositive(row.ewmaVolatility())&&finite(row.dailyReturns()))dates.computeIfAbsent(row.date(),unused->new ArrayList<>()).add(row);
        List<IndexReturn> result=new ArrayList<>();for(var entry:dates.entrySet()){double sum=0;for(var row:entry.getValue())sum+=1/row.ewmaVolatility();double value=0;if(sum>0&&Double.isFinite(sum))for(var row:entry.getValue())value+=row.dailyReturns()*(1/row.ewmaVolatility())/sum;result.add(new IndexReturn(entry.getKey(),value));}return result;
    }

    /** Correlation version from the reference script; its sqrt(diag(corr)) factor is one. */
    public static List<IndexReturn> createRiskParityIndexWithCorrelation(List<FundReturn> rows){
        TreeMap<String,List<FundReturn>> byFund=new TreeMap<>();for(var row:rows)if(finitePositive(row.ewmaVolatility()))byFund.computeIfAbsent(row.fund(),unused->new ArrayList<>()).add(row);
        Map<String,Double> weightsRaw=new TreeMap<>();double weightSum=0;for(var e:byFund.entrySet()){double mean=e.getValue().stream().map(FundReturn::ewmaVolatility).mapToDouble(Double::doubleValue).average().orElse(Double.NaN);if(finitePositive(mean)){double weight=1/mean;weightsRaw.put(e.getKey(),weight);weightSum+=weight;}}
        TreeMap<String,Double> daily=new TreeMap<>();for(var row:rows){Double weight=weightsRaw.get(row.fund());if(weight!=null&&finite(row.dailyReturns()))daily.merge(row.date(),row.dailyReturns()*weight/weightSum,Double::sum);}
        return daily.entrySet().stream().map(e->new IndexReturn(e.getKey(),e.getValue())).toList();
    }

    public static List<EquityPoint> generateEquityCurve(List<IndexReturn> returns,double initialValue){
        List<IndexReturn> sorted=new ArrayList<>(returns);sorted.sort(Comparator.comparing(IndexReturn::date));List<EquityPoint> result=new ArrayList<>(sorted.size());double equity=initialValue;for(var row:sorted){equity*=1+row.value();result.add(new EquityPoint(row.date(),row.value(),equity));}return result;
    }
    private static boolean finite(Double x){return x!=null&&Double.isFinite(x);}
    private static boolean finitePositive(Double x){return finite(x)&&x>0;}
}
