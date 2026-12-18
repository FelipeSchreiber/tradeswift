package com.tradeswift.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tradeswift.math.BlackScholes;
import com.tradeswift.math.LocalVolSurface;
import com.tradeswift.math.MarketSurface;
import com.tradeswift.math.SmileInterpolation;
import com.tradeswift.math.VolatilityModels;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.ArrayList;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** HTTP contracts for options interpolation and local-volatility analysis. */
@Path("/api")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class OptionsAnalyticsResource {
    public static class MarketInput {
        public double spot = 5.4, rd = .105, rf = .05, noise_bps = 15;
        public BigInteger seed = BigInteger.valueOf(42);
        MarketSurface.Parameters parameters() {
            if (!Double.isFinite(spot) || !Double.isFinite(rd) || !Double.isFinite(rf)
                    || !Double.isFinite(noise_bps)) throw new IllegalArgumentException("market inputs must be finite");
            return new MarketSurface.Parameters(spot, rd, rf, seed, noise_bps);
        }
    }
    public static class InterpolationInput {
        public MarketInput market = new MarketInput();
        public String tenor = "3M";
        public String method;
        public double beta = .5;
    }
    public static class DecomposeInput {
        public MarketInput market = new MarketInput();
        public String method = "svi";
        public double k = 0, T = .5;
    }
    public static class LocalVolSurfaceInput extends MarketInput {
        public MarketInput market;
        public String method;
        MarketInput selectedMarket(){return market==null?this:market;}
    }
    public static class GreeksInput {
        public MarketInput market = new MarketInput();
        public String option = "call", style = "european", method = "svi";
        @JsonProperty("T") public double time = .5;
        @JsonProperty("K") public double strike = 5.4;
    }
    public static class SimulationInput {
        public MarketInput market=new MarketInput();
        public String model="local_vol",method="svi";
        public Double sigma,v0,theta;
        public double kappa=2.0,xi=.5,rho=-.5;
        @JsonProperty("T") public double time=.5;
        public int n_paths=20000,n_keep=80;
    }
    public static class PriceInput {
        public MarketInput market = new MarketInput();
        public String option = "call";
        public String style = "european", method = "svi";
        @JsonProperty("T") public double time = .5;
        @JsonProperty("K") public double strike = 5.4;
        public int n_paths = 40000;
    }

    @POST @Path("/interpolation")
    public Map<String, Object> interpolation(InterpolationInput input) {
        if (input == null || input.market == null) throw new IllegalArgumentException("market is required");
        if (!Double.isFinite(input.beta) || input.beta < 0 || input.beta > 1)
            throw new IllegalArgumentException("beta must be between zero and one");
        var parameters = input.market.parameters();
        // Only the 18-tenor UI contract includes a method in InterpIn.
        var points = input.method == null ? MarketSurface.generateOptionsSurface(parameters)
                                          : MarketSurface.generate(parameters);
        var groups = group(points);
        List<String> tenors = new ArrayList<>(groups.keySet());
        String tenor = tenors.contains(input.tenor) ? input.tenor : tenors.get(tenors.size() / 2);
        List<MarketSurface.Point> selected = groups.get(tenor);
        double time = selected.getFirst().time(), forward = selected.getFirst().forward();
        double[] k = selected.stream().mapToDouble(MarketSurface.Point::logMoneyness).toArray();
        double[] iv = selected.stream().mapToDouble(MarketSurface.Point::impliedVolatility).toArray();
        double[] strikes = selected.stream().mapToDouble(MarketSurface.Point::strike).toArray();
        var svi = VolatilityModels.fitSviSlice(k, iv, time);
        var sabr = VolatilityModels.fitSabrSlice(forward, strikes, iv, time, input.beta);
        double[] fine = linspace(k[0] - .02, k[k.length - 1] + .02, 160);
        List<Map<String,Object>> market = new ArrayList<>(), sviCurve = new ArrayList<>(), sabrCurve = new ArrayList<>();
        for (int i=0;i<k.length;i++) market.add(Map.of("k", k[i], "iv", iv[i]));
        for (double x : fine) {
            sviCurve.add(Map.of("k", x, "iv", VolatilityModels.sviImpliedVol(x, time, svi.params())));
            sabrCurve.add(Map.of("k", x, "iv", VolatilityModels.sabrVol(forward, forward*Math.exp(x), time, sabr.params())));
        }
        String method = normalizeMethod(input.method);
        // The full surface uses the default SABR beta, independent of the selected smile.
        var fitted = buildLocalVol(parameters, groups, method);
        double[] kGrid = linspace(-.25, .25, 50);
        List<List<Double>> z = new ArrayList<>(); List<Double> times = new ArrayList<>();
        for (String name : tenors) {
            double t = groups.get(name).getFirst().time(); times.add(t);
            List<Double> row = new ArrayList<>();
            for (double x : kGrid) row.add(Math.sqrt(Math.max(fitted.totalVariance(x, t), 1e-10) / t));
            z.add(row);
        }
        var sviParams = svi.params(); var sabrParams = sabr.params();
        Map<String,Object> methods = new LinkedHashMap<>();
        for (String id : List.of("linear", "spline", "poly")) {
            var fit = SmileInterpolation.fit(k, iv, id);
            List<Map<String,Object>> curve = new ArrayList<>();
            for (double x : fine) curve.add(Map.of("k", x, "iv", fit.volatility().applyAsDouble(x)));
            double error = 0;
            for (int i = 0; i < k.length; i++) {
                double diff = fit.volatility().applyAsDouble(k[i]) - iv[i];
                error += diff * diff;
            }
            Map<String,Object> data = new LinkedHashMap<>();
            data.put("params", fit.parameters());
            data.put("rmse", Math.sqrt(error / k.length));
            data.put("curve", curve);
            methods.put(id, data);
        }
        methods.put("svi", Map.of("params", Map.of("a", sviParams.a(), "b", sviParams.b(),
                "rho", sviParams.rho(), "m", sviParams.m(), "sigma", sviParams.sigma()),
                "rmse", svi.rmse(), "curve", sviCurve));
        methods.put("sabr", Map.of("params", Map.of("alpha", sabrParams.alpha(), "beta", sabrParams.beta(),
                "rho", sabrParams.rho(), "nu", sabrParams.nu()), "rmse", sabr.rmse(), "curve", sabrCurve));
        var labels = Map.of("linear", "Linear por partes", "spline", "Spline cubico",
                "poly", "Polinomial (grau 2)", "svi", "SVI (Gatheral)", "sabr", "SABR (Hagan)");
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("tenor", tenor);
        result.put("T", time);
        result.put("F", forward);
        result.put("market", market);
        result.put("method", method);
        result.put("labels", labels);
        result.put("methods", methods);
        result.put("svi", methods.get("svi"));
        result.put("sabr", methods.get("sabr"));
        result.put("surface", Map.of("ks", toList(kGrid), "Ts", times, "z", z));
        result.put("tenors", tenors);
        return result;
    }

    @POST @Path("/localvol/surface")
    public Map<String,Object> localVolSurface(LocalVolSurfaceInput input) {
        if(input==null)throw new IllegalArgumentException("market is required");
        String method = normalizeMethod(input.method);
        boolean extended = input.market != null || input.method != null;
        var p = input.selectedMarket().parameters();
        var points = extended ? MarketSurface.generate(p) : MarketSurface.generateOptionsSurface(p);
        var lv = buildLocalVol(p, group(points), method);
        double[] ks = linspace(-.22, .22, 45);
        double[] ts = linspace(points.getFirst().time(), points.getLast().time(), 35);
        List<List<Double>> local = new ArrayList<>(), implied = new ArrayList<>();
        for (double t : ts) {
            List<Double> localRow = new ArrayList<>(), impliedRow = new ArrayList<>();
            for (double k : ks) { localRow.add(lv.localVol(k,t)); impliedRow.add(lv.impliedVol(k,t)); }
            local.add(localRow); implied.add(impliedRow);
        }
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("ks", toList(ks));
        result.put("Ts", toList(ts));
        result.put("local", local);
        result.put("implied", implied);
        if (extended) result.put("method", method);
        return result;
    }

    @POST @Path("/localvol/decompose")
    public Map<String,Object> localVolDecompose(DecomposeInput input) {
        if (input == null || input.market == null) throw new IllegalArgumentException("market is required");
        String method = normalizeMethod(input.method);
        var lv = buildLocalVol(input.market,method);
        double min = MarketSurface.tenors().getFirst().time(), max = MarketSurface.tenors().getLast().time();
        double time = Math.max(min, Math.min(max, input.T));
        var d = lv.decompose(input.k, time);
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("method", method); result.put("T_min", min); result.put("T_max", max);
        result.put("k", d.k()); result.put("T", d.time()); result.put("w", d.w()); result.put("implied_vol", d.impliedVol());
        result.put("dwdk", d.dwdk()); result.put("d2wdk2", d.d2wdk2()); result.put("dwdT", d.dwdT());
        result.put("term_skew", d.termSkew()); result.put("term_quartic", d.termQuartic());
        result.put("term_curv", d.termCurvature()); result.put("denom", d.denominator());
        result.put("v_loc", d.localVariance()); result.put("sigma_lv", d.localVol());
        return result;
    }

    @POST @Path("/localvol/price")
    public Map<String,Object> localVolPrice(PriceInput input) {
        if (input == null || input.market == null) throw new IllegalArgumentException("market is required");
        var p = input.market.parameters();
        if (!(input.time > 0) || !(input.strike > 0) || input.n_paths < 2)
            throw new IllegalArgumentException("time and strike must be positive and n_paths at least two");
        String method=normalizeMethod(input.method);var lv = buildLocalVol(p, group(MarketSurface.generateOptionsSurface(p)), method);
        double forward = BlackScholes.forward(p.spot(), p.domesticRate(), p.foreignRate(), input.time);
        double k = Math.log(input.strike / forward), iv = lv.impliedVol(k, input.time);
        double bs = BlackScholes.price(p.spot(), input.strike, input.time, p.domesticRate(), p.foreignRate(), iv, input.option);
        double[] mc = lv.monteCarloPrice(input.strike, input.time, input.option, input.n_paths, 60, 7);
        double price=mc[0],stderr=mc[1],early=0;
        if("american".equals(input.style)){var amer=lv.leastSquaresPrice(input.strike,input.time,input.option,input.n_paths,7);price=amer.price();stderr=amer.standardError();early=price-mc[0];}
        Map<String,Object> result=new LinkedHashMap<>();result.put("style",input.style);result.put("method",method);result.put("price",price);result.put("stderr",stderr);
        result.put("european_mc",mc[0]);result.put("early_exercise",early);result.put("bs",bs);result.put("iv",iv);result.put("F",forward);
        result.put("k",k);result.put("local_vol",lv.localVol(k,input.time));result.put("diff",price-bs);return result;
    }

    @POST @Path("/price")
    public Map<String,Object> price(PriceInput input) {
        if(input==null||input.market==null)throw new IllegalArgumentException("market is required");
        if(!(input.time>0)||!(input.strike>0)||input.n_paths<2)throw new IllegalArgumentException("time and strike must be positive and n_paths at least two");
        var p=input.market.parameters();String method=normalizeMethod(input.method);var lv=buildLocalVol(input.market,method);
        double forward=BlackScholes.forward(p.spot(),p.domesticRate(),p.foreignRate(),input.time),k=Math.log(input.strike/forward),iv=lv.impliedVol(k,input.time);
        double bs=BlackScholes.price(p.spot(),input.strike,input.time,p.domesticRate(),p.foreignRate(),iv,input.option);
        double[] euro=lv.monteCarloPrice(input.strike,input.time,input.option,input.n_paths,60,7);
        double price=euro[0],stderr=euro[1],early=0;
        if("american".equals(input.style)){var amer=lv.leastSquaresPrice(input.strike,input.time,input.option,input.n_paths,7);price=amer.price();stderr=amer.standardError();early=price-euro[0];}
        Map<String,Object> result=new LinkedHashMap<>();result.put("style",input.style);result.put("method",method);result.put("price",price);result.put("stderr",stderr);
        result.put("european_mc",euro[0]);result.put("early_exercise",early);result.put("bs",bs);result.put("iv",iv);result.put("F",forward);
        result.put("k",k);result.put("local_vol",lv.localVol(k,input.time));result.put("diff",price-bs);return result;
    }

    @POST @Path("/greeks")
    public Map<String,Object> greeks(GreeksInput input) {
        if (input == null || input.market == null) throw new IllegalArgumentException("market is required");
        if (!(input.time > 0) || !(input.strike > 0)) throw new IllegalArgumentException("time and strike must be positive");
        var p = input.market.parameters();String method=normalizeMethod(input.method); var lv = buildLocalVol(input.market,method);
        List<Double> spots = new ArrayList<>(), ivs = new ArrayList<>(), delta = new ArrayList<>(), gamma = new ArrayList<>();
        List<Double> vega = new ArrayList<>(), theta = new ArrayList<>(), rho = new ArrayList<>();
        for (int i=0;i<60;i++) {
            double spot = .8*p.spot() + .4*p.spot()*i/59.0;
            double forward = BlackScholes.forward(spot,p.domesticRate(),p.foreignRate(),input.time);
            double k = Math.log(input.strike/forward), vol = lv.impliedVol(k,input.time);
            spots.add(spot); ivs.add(vol);
            delta.add(BlackScholes.delta(spot,input.strike,input.time,p.domesticRate(),p.foreignRate(),vol,input.option));
            gamma.add(BlackScholes.gamma(spot,input.strike,input.time,p.domesticRate(),p.foreignRate(),vol));
            vega.add(BlackScholes.vega(spot,input.strike,input.time,p.domesticRate(),p.foreignRate(),vol)/100.0);
            theta.add(BlackScholes.theta(spot,input.strike,input.time,p.domesticRate(),p.foreignRate(),vol,input.option)/365.0);
            rho.add(BlackScholes.rho(spot,input.strike,input.time,p.domesticRate(),p.foreignRate(),vol,input.option)/100.0);
        }
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("spots",spots);result.put("iv",ivs);result.put("delta",delta);result.put("gamma",gamma);
        result.put("vega",vega);result.put("theta",theta);result.put("rho",rho);result.put("method",method);
        result.put("style",input.style);result.put("spot",p.spot());result.put("K",input.strike);result.put("T",input.time);
        return result;
    }

    @POST @Path("/simulate")
    public Map<String,Object> simulate(SimulationInput input) {
        if(input==null||input.market==null)throw new IllegalArgumentException("market is required");
        String method=normalizeMethod(input.method);var lv=buildLocalVol(input.market,method);
        String requestedModel=input.model;
        String model=List.of("local_vol","gbm","slv").contains(requestedModel)?requestedModel:"local_vol";
        var summary=lv.simulatePaths(model,input.time,input.sigma,input.v0,input.kappa,input.theta,input.xi,input.rho,input.n_paths,input.n_keep,60,7);
        Map<String,Object> st=new LinkedHashMap<>();st.put("x",summary.terminalX());st.put("density",summary.terminalDensity());
        Map<String,Object> result=new LinkedHashMap<>();result.put("t",summary.times());result.put("paths",summary.paths());result.put("ST",st);
        result.put("mean",summary.mean());result.put("std",summary.standardDeviation());result.put("F",summary.forward());
        result.put("model",requestedModel);result.put("method",method);result.put("T",input.time);return result;
    }

    private static LinkedHashMap<String,List<MarketSurface.Point>> group(List<MarketSurface.Point> points) {
        LinkedHashMap<String,List<MarketSurface.Point>> groups = new LinkedHashMap<>();
        for (var p : points) groups.computeIfAbsent(p.tenor(), unused -> new ArrayList<>()).add(p);
        return groups;
    }
    private static String normalizeMethod(String method){return method != null && List.of("svi","sabr","poly","spline","linear").contains(method)?method:"svi";}
    private static LocalVolSurface buildLocalVol(MarketInput input,String method) {
        if (input == null) throw new IllegalArgumentException("market is required");
        var p = input.parameters();
        return buildLocalVol(p, group(MarketSurface.generate(p)), method);
    }
    private static LocalVolSurface buildLocalVol(MarketSurface.Parameters p,
            Map<String,List<MarketSurface.Point>> groups, String method) {
        List<LocalVolSurface.Slice> slices=new ArrayList<>();
        for(var e:groups.entrySet()) {
            var g=e.getValue();double t=g.getFirst().time(),forward=g.getFirst().forward();
            double[] k=g.stream().mapToDouble(MarketSurface.Point::logMoneyness).toArray(),iv=g.stream().mapToDouble(MarketSurface.Point::impliedVolatility).toArray();
            java.util.function.DoubleUnaryOperator vol;
            if("svi".equals(method)){var fit=VolatilityModels.fitSviSlice(k,iv,t);var params=fit.params();vol=x->VolatilityModels.sviImpliedVol(x,t,params);}
            else if("sabr".equals(method)){double[] strikes=g.stream().mapToDouble(MarketSurface.Point::strike).toArray();var fit=VolatilityModels.fitSabrSlice(forward,strikes,iv,t,.5);var params=fit.params();vol=x->VolatilityModels.sabrVol(forward,forward*Math.exp(x),t,params);}
            else vol=SmileInterpolation.fit(k,iv,method).volatility();
            var fitVol=vol;slices.add(new LocalVolSurface.Slice(t,x->{double v=Math.max(fitVol.applyAsDouble(x),1e-8);return v*v*t;}));
        }
        return new LocalVolSurface(slices,p.spot(),p.domesticRate(),p.foreignRate());
    }
    private static double[] linspace(double start,double end,int count) {
        double[] values=new double[count]; for(int i=0;i<count;i++) values[i]=i==count-1?end:start+(end-start)*i/(count-1); return values;
    }
    private static List<Double> toList(double[] values) { List<Double> result=new ArrayList<>(values.length);for(double v:values)result.add(v);return result; }
}
