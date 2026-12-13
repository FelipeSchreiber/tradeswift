package com.tradeswift.math;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

public final class VolatilityModels {
    public record SviParams(double a, double b, double rho, double m, double sigma) {}
    public record SabrParams(double alpha, double beta, double rho, double nu) {}
    public record SviFit(SviParams params, double rmse) {}
    public record SabrFit(SabrParams params, double rmse) {}
    public record SurfacePoint(String tenor, double time, double logMoneyness, double impliedVolatility) {}
    @FunctionalInterface private interface Residual { double[] at(double[] x); }

    private VolatilityModels() {}

    public static double marketVolatility(double k, double time) {
        double atm = .105 + .035 * Math.sqrt(time);
        double skew = .10 + .22 * Math.exp(-1.5 * time);
        double curvature = .20 + .90 * Math.exp(-2 * time);
        return atm + skew * k + curvature * k * k;
    }

    public static double sviTotalVariance(double k, SviParams p) {
        double d = k - p.m();
        return p.a() + p.b() * (p.rho() * d + Math.sqrt(d * d + p.sigma() * p.sigma()));
    }

    public static double sviImpliedVol(double k, double time, SviParams p) {
        return Math.sqrt(Math.max(sviTotalVariance(k, p), 1e-10) / time);
    }

    public static double sabrVol(double forward, double strike, double time, SabrParams p) {
        double oneMinusBeta = 1 - p.beta();
        double fkBeta = Math.pow(forward * strike, oneMinusBeta / 2);
        double logFk = Math.log(forward / strike);
        double z = (p.nu() / p.alpha()) * fkBeta * logFk;
        double root = Math.sqrt(1 - 2 * p.rho() * z + z * z);
        double xz = Math.log((root + z - p.rho()) / (1 - p.rho()));
        double zOverX = Math.abs(z) < 1e-7 ? 1 : z / (xz == 0 ? 1e-12 : xz);
        double logSquared = logFk * logFk;
        double betaSquared = oneMinusBeta * oneMinusBeta;
        double a = p.alpha() / (fkBeta * (1 + betaSquared * logSquared / 24
                + betaSquared * betaSquared * logSquared * logSquared / 1920));
        double b = 1 + (betaSquared * p.alpha() * p.alpha() / (24 * fkBeta * fkBeta)
                + p.rho() * p.beta() * p.nu() * p.alpha() / (4 * fkBeta)
                + (2 - 3 * p.rho() * p.rho()) * p.nu() * p.nu() / 24) * time;
        return a * zOverX * b;
    }

    /** Fit the raw SVI slice using the bounds and initial point from src/svi.py. */
    public static SviFit fitSviSlice(double[] k, double[] iv, double time) {
        validateSlice(k, iv, time);
        double[] w = new double[k.length];
        for (int i=0;i<k.length;i++) w[i]=iv[i]*iv[i]*time;
        double atm = interpolate(k, w, 0);
        double[] initial={Math.max(atm*.5,1e-4),.1,-.3,0,.1};
        Residual residual=v->{
            SviParams p=new SviParams(v[0],v[1],v[2],v[3],v[4]);
            double[] e=new double[k.length];for(int i=0;i<e.length;i++)e[i]=sviTotalVariance(k[i],p)-w[i];return e;
        };
        double[] lower={-1,1e-6,-.999,-1,1e-4}, upper={1,5,.999,1,2};
        double[][] starts={initial,
                {initial[0],3,.99,.5,.1},
                {initial[0],4,.99,.7,.1}};
        double[] x=null; double bestCost=Double.POSITIVE_INFINITY;
        for(double[] start:starts) {
            double[] candidate=boundedLeastSquares(residual,start,lower,upper);
            double cost=dot(residual.at(candidate),residual.at(candidate));
            if(cost<bestCost){x=candidate;bestCost=cost;}
        }
        SviParams p=new SviParams(x[0],x[1],x[2],x[3],x[4]);
        double sum=0;for(int i=0;i<k.length;i++){double e=sviImpliedVol(k[i],time,p)-iv[i];sum+=e*e;}
        return new SviFit(p,Math.sqrt(sum/k.length));
    }

    /** Fit SABR alpha/rho/nu with beta fixed, matching src/sabr.py's bounds and start. */
    public static SabrFit fitSabrSlice(double forward, double[] strikes, double[] iv, double time, double beta) {
        validateSlice(strikes,iv,time);
        if (!(forward>0) || !(beta>=0 && beta<=1)) throw new IllegalArgumentException("forward and beta are invalid");
        for(double strike:strikes) if(!(strike>0)) throw new IllegalArgumentException("strikes must be positive");
        double atm=Arrays.stream(iv).average().orElseThrow();
        if(strikes[0]<forward && forward<strikes[strikes.length-1]) atm=interpolate(strikes,iv,forward);
        double[] initial={atm*Math.pow(forward,1-beta),-.3,.6};
        double[] x=boundedLeastSquares(v->{
            SabrParams p=new SabrParams(v[0],beta,v[1],v[2]);double[] e=new double[iv.length];
            for(int i=0;i<e.length;i++)e[i]=sabrVol(forward,strikes[i],time,p)-iv[i];return e;
        },initial,new double[]{1e-4,-.999,1e-4},new double[]{5,.999,5});
        SabrParams p=new SabrParams(x[0],beta,x[1],x[2]);double sum=0;
        for(int i=0;i<iv.length;i++){double e=sabrVol(forward,strikes[i],time,p)-iv[i];sum+=e*e;}
        return new SabrFit(p,Math.sqrt(sum/iv.length));
    }

    /** Group and fit the SVI surface by tenor, sorting each slice by log-moneyness. */
    public static java.util.Map<String,SviParams> fitSviSurface(List<SurfacePoint> points) {
        TreeMap<String,List<SurfacePoint>> groups=new TreeMap<>();
        for(SurfacePoint point:points) groups.computeIfAbsent(point.tenor(),ignored->new ArrayList<>()).add(point);
        TreeMap<String,SviParams> fitted=new TreeMap<>();
        for(var entry:groups.entrySet()) {
            List<SurfacePoint> group=entry.getValue();group.sort(Comparator.comparingDouble(SurfacePoint::logMoneyness));
            double time=group.getFirst().time();double[] k=new double[group.size()],iv=new double[group.size()];
            for(int i=0;i<group.size();i++){k[i]=group.get(i).logMoneyness();iv[i]=group.get(i).impliedVolatility();}
            fitted.put(entry.getKey(),fitSviSlice(k,iv,time).params());
        }
        return java.util.Collections.unmodifiableMap(fitted);
    }

    private static void validateSlice(double[] x,double[] iv,double time) {
        if(x==null||iv==null||x.length!=iv.length||x.length==0||!(time>0)||!Double.isFinite(time))throw new IllegalArgumentException("invalid volatility slice");
        for(int i=0;i<x.length;i++)if(!Double.isFinite(x[i])||!Double.isFinite(iv[i]))throw new IllegalArgumentException("slice values must be finite");
    }
    private static double interpolate(double[] x,double[] y,double at) {
        if(at<=x[0])return y[0];if(at>=x[x.length-1])return y[y.length-1];
        for(int i=1;i<x.length;i++)if(at<=x[i])return y[i-1]+(y[i]-y[i-1])*(at-x[i-1])/(x[i]-x[i-1]);return y[y.length-1];
    }
    private static double[] boundedLeastSquares(Residual residual,double[] start,double[] lower,double[] upper) {
        int n=start.length;double[] x=start.clone();for(int i=0;i<n;i++)x[i]=Math.max(lower[i],Math.min(upper[i],x[i]));
        double[] f=residual.at(x);double cost=dot(f,f)*.5,lambda=1e-3;
        for(int iter=0;iter<5000;iter++) {
            double[][] j=new double[f.length][n];
            for(int c=0;c<n;c++) {
                double h=Math.sqrt(Math.ulp(1.0))*Math.max(Math.abs(x[c]),1),old=x[c];
                x[c]=Math.min(upper[c],old+h);double[] plus=residual.at(x);
                x[c]=Math.max(lower[c],old-h);double[] minus=residual.at(x);x[c]=old;
                double den=Math.min(upper[c],old+h)-Math.max(lower[c],old-h);
                for(int r=0;r<f.length;r++)j[r][c]=den==0?0:(plus[r]-minus[r])/den;
            }
            double[][] normal=new double[n][n];double[] gradient=new double[n];
            for(int a=0;a<n;a++){for(int r=0;r<f.length;r++)gradient[a]+=j[r][a]*f[r];for(int b=0;b<n;b++)for(int r=0;r<f.length;r++)normal[a][b]+=j[r][a]*j[r][b];}
            if(maxAbs(gradient)<1e-8)break;
            for(int a=0;a<n;a++)normal[a][a]+=lambda*Math.max(normal[a][a],1e-12);
            double[] rhs=new double[n];for(int i=0;i<n;i++)rhs[i]=-gradient[i];double[] step=solve(normal,rhs);
            double[] trial=x.clone();for(int i=0;i<n;i++)trial[i]=Math.max(lower[i],Math.min(upper[i],x[i]+step[i]));
            double[] next=residual.at(trial);double nextCost=dot(next,next)*.5;
            if(nextCost<cost){double movement=0;for(int i=0;i<n;i++)movement=Math.max(movement,Math.abs(trial[i]-x[i]));x=trial;f=next;if(cost-nextCost<1e-14||movement<1e-10)break;cost=nextCost;lambda=Math.max(lambda/3,1e-12);}
            else lambda=Math.min(lambda*10,1e12);
        }
        return x;
    }
    private static double[] solve(double[][] a,double[] b) {
        int n=b.length;double[][] m=new double[n][n+1];for(int i=0;i<n;i++){System.arraycopy(a[i],0,m[i],0,n);m[i][n]=b[i];}
        for(int p=0;p<n;p++){int q=p;for(int i=p+1;i<n;i++)if(Math.abs(m[i][p])>Math.abs(m[q][p]))q=i;double[] t=m[p];m[p]=m[q];m[q]=t;if(Math.abs(m[p][p])<1e-20){m[p][p]+=1e-12;}double d=m[p][p];for(int j=p;j<=n;j++)m[p][j]/=d;for(int i=0;i<n;i++)if(i!=p){double z=m[i][p];for(int j=p;j<=n;j++)m[i][j]-=z*m[p][j];}}
        double[] x=new double[n];for(int i=0;i<n;i++)x[i]=m[i][n];return x;
    }
    private static double dot(double[] x,double[] y){double s=0;for(int i=0;i<x.length;i++)s+=x[i]*y[i];return s;}
    private static double maxAbs(double[] x){double m=0;for(double v:x)m=Math.max(m,Math.abs(v));return m;}
}
