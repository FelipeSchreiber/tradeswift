package com.tradeswift.math;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

public final class LocalVolSurface {
    public record Slice(double time, DoubleUnaryOperator variance) {}
    public record Decomposition(double k, double time, double w, double impliedVol,
            double dwdk, double d2wdk2, double dwdT, double termSkew, double termQuartic,
            double termCurvature, double denominator, double localVariance, double localVol) {}
    public record PathSummary(List<Double> times, List<List<Double>> paths, List<Double> terminalX,
            List<Double> terminalDensity, double mean, double standardDeviation, double forward) {}
    public record PriceEstimate(double price,double standardError) {}

    private final List<Slice> slices;
    private final double spot;
    private final double domesticRate;
    private final double foreignRate;

    public LocalVolSurface(List<Slice> slices, double spot, double domesticRate, double foreignRate) {
        var sorted = new ArrayList<>(slices);
        sorted.sort(Comparator.comparingDouble(Slice::time));
        this.slices = List.copyOf(sorted);
        this.spot = spot;
        this.domesticRate = domesticRate;
        this.foreignRate = foreignRate;
    }

    public double totalVariance(double k, double time) {
        Slice first = slices.getFirst(), last = slices.getLast();
        if (time <= first.time()) return first.variance().applyAsDouble(k) * (time / first.time());
        if (time >= last.time()) return last.variance().applyAsDouble(k) * (time / last.time());
        if (Double.isNaN(time)) throw new IllegalArgumentException("Time is not comparable");
        int index = 1;
        while (index < slices.size() && slices.get(index).time() < time) index++;
        if (index == slices.size()) throw new IllegalArgumentException("Time is not comparable");
        Slice low = slices.get(index - 1), high = slices.get(index);
        double weight = (time - low.time()) / (high.time() - low.time());
        return (1 - weight) * low.variance().applyAsDouble(k)
                + weight * high.variance().applyAsDouble(k);
    }

    public double impliedVol(double k, double time) {
        return Math.sqrt(Math.max(totalVariance(k, time), 1e-10) / time);
    }

    public Decomposition decompose(double k, double time) {
        double dk = 1e-3;
        double dt = Math.max(1e-4, time * 1e-3);
        double w = Math.max(totalVariance(k, time), 1e-8);
        double plus = totalVariance(k + dk, time), minus = totalVariance(k - dk, time);
        double dwdk = (plus - minus) / (2 * dk);
        double d2wdk2 = (plus - 2 * w + minus) / (dk * dk);
        double tp = time + dt, tm = Math.max(time - dt, 1e-6);
        double dwdT = (totalVariance(k, tp) - totalVariance(k, tm)) / (tp - tm);
        double skew = -(k / w) * dwdk;
        double quartic = .25 * (-.25 - 1 / w + k * k / (w * w)) * dwdk * dwdk;
        double curvature = .5 * d2wdk2;
        double denominator = Math.max(1 + skew + quartic + curvature, 1e-6);
        double localVariance = Math.max(Math.max(dwdT, 1e-8) / denominator, 1e-8);
        return new Decomposition(k, time, w, Math.sqrt(Math.max(w, 1e-10) / time), dwdk,
                d2wdk2, dwdT, skew, quartic, curvature, denominator,
                localVariance, Math.sqrt(localVariance));
    }

    public double localVol(double k, double time) {
        return decompose(k, time).localVol();
    }

    public double localVolFromSpot(double value, double time) {
        double effectiveTime = Math.max(time, 1e-6);
        double f = BlackScholes.forward(spot, domesticRate, foreignRate, effectiveTime);
        return localVol(Math.log(value / f), effectiveTime);
    }

    /** Seeded local-vol, GBM, or decoupled SLV path ensemble with terminal density. */
    public PathSummary simulatePaths(String model, double time, Double sigma, Double v0, double kappa,
            Double theta, double xi, double rho, int paths, int keep, int bins, long seed) {
        if (paths < 2 || bins < 1 || !(time > 0))
            throw new IllegalArgumentException("time must be positive, paths at least two, and bins positive");
        final int steps=60;
        double dt=time/steps, sqrtDt=Math.sqrt(dt), drift=(domesticRate-foreignRate)*dt;
        NumpyRandom random=new NumpyRandom(seed);
        double[] logSpot=new double[paths],variance=new double[paths];
        java.util.Arrays.fill(logSpot,Math.log(spot));
        double[][] matrix=new double[steps+1][paths];
        System.arraycopy(logSpot,0,matrix[0],0,paths);
        if ("gbm".equals(model)) {
            if(sigma==null||!Double.isFinite(sigma)||sigma<=0)sigma=impliedVol(0,time);
            for(int step=0;step<steps;step++){
                double[] z=new double[paths];for(int i=0;i<paths;i++)z[i]=random.normal();
                for(int i=0;i<paths;i++)logSpot[i]+=drift-.5*sigma*sigma*dt+sigma*sqrtDt*z[i];
                System.arraycopy(logSpot,0,matrix[step+1],0,paths);
            }
        } else if ("slv".equals(model)) {
            double atm=impliedVol(0,time);double initial=v0==null||!Double.isFinite(v0)||v0<=0?atm*atm:v0;
            double longRun=theta==null||!Double.isFinite(theta)||theta<=0?atm*atm:theta;
            rho=Math.max(-.999,Math.min(.999,rho));java.util.Arrays.fill(variance,initial);
            for(int step=0;step<steps;step++){
                double t=step*dt,expected=Math.max(longRun+(initial-longRun)*Math.exp(-kappa*t),1e-8);
                double[] spotVol=new double[paths],zv=new double[paths],zperp=new double[paths];
                for(int i=0;i<paths;i++)spotVol[i]=Math.max(1e-3,Math.min(5.0,localVolFromSpot(Math.exp(logSpot[i]),t+dt/2)));
                for(int i=0;i<paths;i++)zv[i]=random.normal();for(int i=0;i<paths;i++)zperp[i]=random.normal();
                for(int i=0;i<paths;i++){double vp=Math.max(variance[i],0),lev=Math.max(1e-3,Math.min(20.0,spotVol[i]/Math.sqrt(expected))),vol=lev*Math.sqrt(vp),zs=rho*zv[i]+Math.sqrt(1-rho*rho)*zperp[i];logSpot[i]+=drift-.5*vol*vol*dt+vol*sqrtDt*zs;variance[i]+=kappa*(longRun-vp)*dt+xi*Math.sqrt(vp)*sqrtDt*zv[i];}
                System.arraycopy(logSpot,0,matrix[step+1],0,paths);
            }
        } else {
            for(int step=0;step<steps;step++){
                double t=step*dt;double[] z=new double[paths],vol=new double[paths];
                for(int i=0;i<paths;i++)vol[i]=Math.max(1e-3,Math.min(5.0,localVolFromSpot(Math.exp(logSpot[i]),t+dt/2)));
                for(int i=0;i<paths;i++)z[i]=random.normal();
                for(int i=0;i<paths;i++)logSpot[i]+=drift-.5*vol[i]*vol[i]*dt+vol[i]*sqrtDt*z[i];
                System.arraycopy(logSpot,0,matrix[step+1],0,paths);
            }
        }
        int count=keep<0?Math.max(0,paths+keep):Math.min(paths,keep);List<Double> times=new ArrayList<>(steps+1);
        for(int i=0;i<=steps;i++)times.add(time*i/steps);
        List<List<Double>> sample=new ArrayList<>(count);for(int p=0;p<count;p++){List<Double> path=new ArrayList<>(steps+1);for(int i=0;i<=steps;i++)path.add(Math.exp(matrix[i][p]));sample.add(path);}
        double[] terminal=new double[paths];double mean=0,m2=0,min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        for(int i=0;i<paths;i++){terminal[i]=Math.exp(logSpot[i]);double delta=terminal[i]-mean;mean+=delta/(i+1);m2+=delta*(terminal[i]-mean);min=Math.min(min,terminal[i]);max=Math.max(max,terminal[i]);}
        if(min==max){min-=.5;max+=.5;}double width=(max-min)/bins;int[] counts=new int[bins];for(double value:terminal){int index=(int)((value-min)/width);if(index<0)index=0;if(index>=bins)index=bins-1;counts[index]++;}
        List<Double> centers=new ArrayList<>(bins),density=new ArrayList<>(bins);for(int i=0;i<bins;i++){centers.add(min+(i+.5)*width);density.add(counts[i]/(paths*width));}
        return new PathSummary(times,sample,centers,density,mean,Math.sqrt(m2/(paths-1)),BlackScholes.forward(spot,domesticRate,foreignRate,time));
    }

    /** Longstaff-Schwartz American option estimate on seeded local-vol paths. */
    public PriceEstimate leastSquaresPrice(double strike,double time,String option,int paths,long seed) {
        if(!(time>0)||paths<2)throw new IllegalArgumentException("time must be positive and paths at least two");
        int steps=60;double dt=time/steps,sqrtDt=Math.sqrt(dt),drift=(domesticRate-foreignRate)*dt,discount=Math.exp(-domesticRate*dt);
        NumpyRandom random=new NumpyRandom(seed);double[] logSpot=new double[paths];java.util.Arrays.fill(logSpot,Math.log(spot));
        double[][] logPaths=new double[steps+1][paths];System.arraycopy(logSpot,0,logPaths[0],0,paths);
        for(int step=0;step<steps;step++){double[] vol=new double[paths],z=new double[paths];for(int p=0;p<paths;p++)vol[p]=Math.max(1e-3,Math.min(5.0,localVolFromSpot(Math.exp(logSpot[p]),step*dt+dt/2)));for(int p=0;p<paths;p++)z[p]=random.normal();for(int p=0;p<paths;p++)logSpot[p]+=drift-.5*vol[p]*vol[p]*dt+vol[p]*sqrtDt*z[p];System.arraycopy(logSpot,0,logPaths[step+1],0,paths);}
        double[] cash=new double[paths];for(int p=0;p<paths;p++)cash[p]=intrinsic(Math.exp(logPaths[steps][p]),strike,option);
        for(int step=steps-1;step>=1;step--){for(int p=0;p<paths;p++)cash[p]*=discount;
            List<Integer> itm=new ArrayList<>();for(int p=0;p<paths;p++)if(intrinsic(Math.exp(logPaths[step][p]),strike,option)>0)itm.add(p);
            if(itm.size()<3)continue;
            double[][] q=new double[3][itm.size()];
            for(int c=0;c<3;c++)for(int j=0;j<itm.size();j++){double s=Math.exp(logPaths[step][itm.get(j)]);q[c][j]=c==0?1:c==1?s:s*s;}
            double[][] r=new double[3][3];
            for(int c=0;c<3;c++){for(int k=0;k<c;k++){double dot=0;for(int j=0;j<itm.size();j++)dot+=q[k][j]*q[c][j];r[k][c]=dot;for(int j=0;j<itm.size();j++)q[c][j]-=dot*q[k][j];}double norm=0;for(double v:q[c])norm+=v*v;norm=Math.sqrt(norm);r[c][c]=norm;if(norm>0)for(int j=0;j<itm.size();j++)q[c][j]/=norm;}
            double[] rhs=new double[3],beta=new double[3];for(int c=0;c<3;c++)for(int j=0;j<itm.size();j++)rhs[c]+=q[c][j]*cash[itm.get(j)];
            for(int c=2;c>=0;c--){double value=rhs[c];for(int k=c+1;k<3;k++)value-=r[c][k]*beta[k];beta[c]=r[c][c]==0?0:value/r[c][c];}
            for(int p:itm){double s=Math.exp(logPaths[step][p]),continuation=beta[0]+beta[1]*s+beta[2]*s*s,exercise=intrinsic(s,strike,option);if(exercise>=continuation)cash[p]=exercise;}
        }
        double mean=0,m2=0;for(int i=0;i<paths;i++){cash[i]*=discount;double d=cash[i]-mean;mean+=d/(i+1);m2+=d*(cash[i]-mean);}return new PriceEstimate(mean,Math.sqrt(m2/(paths-1)/paths));
    }
    private static double intrinsic(double spot,double strike,String option){return "call".equals(option)?Math.max(spot-strike,0):Math.max(strike-spot,0);}

    /** Seeded Euler simulation matching quant.models.options.local_vol.mc_price. */
    public double[] monteCarloPrice(double strike, double time, String option,
                                    int paths, int steps, long seed) {
        if (paths < 2 || steps < 1 || !(time > 0))
            throw new IllegalArgumentException("time must be positive, paths at least two, and steps positive");
        NumpyRandom random = new NumpyRandom(seed);
        double dt = time / steps, sqrtDt = Math.sqrt(dt), drift = (domesticRate - foreignRate) * dt;
        double[] logSpot = new double[paths];
        java.util.Arrays.fill(logSpot, Math.log(spot));
        double[] normals = new double[paths];
        for (int step = 0; step < steps; step++) {
            double t = step * dt;
            for (int i = 0; i < paths; i++) normals[i] = random.normal();
            for (int i = 0; i < paths; i++) {
                double value = Math.exp(logSpot[i]);
                double sigma = Math.max(1e-3, Math.min(5.0, localVolFromSpot(value, t + dt / 2)));
                logSpot[i] += drift - .5 * sigma * sigma * dt + sigma * sqrtDt * normals[i];
            }
        }
        double mean = 0, m2 = 0, discount = Math.exp(-domesticRate * time);
        for (int i = 0; i < paths; i++) {
            double terminal = Math.exp(logSpot[i]);
            double payoff = "call".equals(option) ? Math.max(terminal - strike, 0) : Math.max(strike - terminal, 0);
            double value = payoff * discount;
            double delta = value - mean;
            mean += delta / (i + 1);
            m2 += delta * (value - mean);
        }
        return new double[]{mean, Math.sqrt(m2 / (paths - 1) / paths)};
    }
}
