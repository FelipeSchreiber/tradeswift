package com.tradeswift.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradeswift.math.BlackScholes;
import com.tradeswift.math.LocalVolSurface;
import com.tradeswift.math.SmileInterpolation;
import com.tradeswift.math.VolatilityModels;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeMap;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Path("/api/binance")
@Produces(MediaType.APPLICATION_JSON)
public class BinanceOptionsResource {
    public static class LocalVolInput { public String underlying="BTCUSDT",method="poly"; public double k=0,T=.25; }
    public static class BinanceSimInput extends LocalVolInput { public String model="local_vol"; public Double sigma,v0,theta; public double kappa=2,xi=.5,rho=-.5; public int n_paths=20000,n_keep=80; }
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final HttpClient CLIENT=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private static volatile JsonNode cachedInfo;
    private static volatile long cacheTime;
    @ConfigProperty(name="tradeswift.binance.eapi",defaultValue="https://eapi.binance.com") String eapi;
    @ConfigProperty(name="tradeswift.binance.spot",defaultValue="https://api.binance.com") String spotApi;

    @GET @Path("/status")
    public Response status(){
        List<Map<String,Object>> services=new ArrayList<>();services.add(check("Binance · Spot API",spotApi+"/api/v3/ping",false));
        services.add(check("Binance · Options API (EAPI)",eapi+"/eapi/v1/ping",false));services.add(check("Binance · System Status",spotApi+"/sapi/v1/system/status",true));
        Map<String,Object> result=new LinkedHashMap<>();result.put("overall",services.stream().allMatch(s->Boolean.TRUE.equals(s.get("ok"))));result.put("services",services);result.put("time",System.currentTimeMillis());return Response.ok(result).build();
    }

    @GET @Path("/options/chain")
    public Response chain(@QueryParam("underlying") @DefaultValue("BTCUSDT") String underlying,
                          @QueryParam("n_expiries") @DefaultValue("14") int nExpiries,
                          @QueryParam("n_strikes") @DefaultValue("16") int nStrikes){
        try {
            JsonNode index=get(eapi+"/eapi/v1/index?underlying="+underlying);double spot=index.path("indexPrice").asDouble(Double.NaN);
            if(!Double.isFinite(spot))throw new IllegalStateException("indexPrice missing from EAPI");
            JsonNode info=exchangeInfo();JsonNode ticker=get(eapi+"/eapi/v1/ticker");Map<String,JsonNode> quotes=new TreeMap<>();if(ticker.isArray())for(JsonNode q:ticker)quotes.put(q.path("symbol").asText(),q);
            TreeMap<Long,TreeMap<Double,Map<String,String>>> byExpiry=new TreeMap<>();
            for(JsonNode symbol:info.path("optionSymbols")){if(!underlying.equals(symbol.path("underlying").asText()))continue;long expiry=symbol.path("expiryDate").asLong();if(expiry<System.currentTimeMillis())continue;double strike=symbol.path("strikePrice").asDouble(Double.NaN);if(!Double.isFinite(strike))continue;String side=symbol.path("side").asText();byExpiry.computeIfAbsent(expiry,k->new TreeMap<>()).computeIfAbsent(strike,k->new LinkedHashMap<>()).put(side,symbol.path("symbol").asText());}
            List<Map<String,Object>> expiries=new ArrayList<>();List<Map.Entry<Long,TreeMap<Double,Map<String,String>>>> expEntries=new ArrayList<>(byExpiry.entrySet());
            expEntries=expEntries.subList(0,sliceEnd(expEntries.size(),nExpiries));
            for(var expiry:expEntries){List<Double> strikes=new ArrayList<>(expiry.getValue().keySet());List<Double> selected=new ArrayList<>();List<Double> below=strikes.stream().filter(k->k<spot).toList();int belowStart=nStrikes>=0?Math.max(0,below.size()-nStrikes):Math.min(below.size(),-nStrikes);selected.addAll(below.subList(belowStart,below.size()));List<Double> above=strikes.stream().filter(k->k>=spot).toList();selected.addAll(above.subList(0,sliceEnd(above.size(),nStrikes)));List<Map<String,Object>> rows=new ArrayList<>();
                for(double strike:selected){Map<String,Object> row=new LinkedHashMap<>();row.put("strike",strike);row.put("atm",false);var symbols=expiry.getValue().get(strike);for(String side:List.of("CALL","PUT")){String key=side.toLowerCase(java.util.Locale.ROOT),symbol=symbols.get(side);JsonNode quote=symbol==null?null:quotes.get(symbol);Double bid=price(quote==null?null:quote.path("bidPrice")),ask=price(quote==null?null:quote.path("askPrice"));Map<String,Object> q=new LinkedHashMap<>();q.put("symbol",symbol);q.put("bid",bid);q.put("ask",ask);q.put("mid",bid!=null&&ask!=null?(bid+ask)/2:null);row.put(key,q);}rows.add(row);}
                if(!rows.isEmpty()){var atm=rows.stream().min(Comparator.comparingDouble(r->Math.abs(((Number)r.get("strike")).doubleValue()-spot))).orElseThrow();atm.put("atm",true);}
                Map<String,Object> item=new LinkedHashMap<>();item.put("expiry",expiry.getKey());item.put("expiry_label",Instant.ofEpochMilli(expiry.getKey()).atZone(ZoneOffset.UTC).toLocalDate().toString());item.put("rows",rows);expiries.add(item);
            }
            Map<String,Object> result=new LinkedHashMap<>();result.put("underlying",underlying);result.put("spot",spot);result.put("time",index.has("time")&&!index.get("time").isNull()?index.get("time").asLong():null);result.put("expiries",expiries);return Response.ok(result).build();
        }catch(Exception e){return Response.status(502).entity(Map.of("detail","Binance EAPI: "+e.getMessage())).build();}
    }

    @GET @Path("/options/surface")
    public Response surface(@QueryParam("underlying") @DefaultValue("BTCUSDT") String underlying){
        var response=chain(underlying,14,16);if(response.getStatus()!=200)return Response.status(502).entity(response.getEntity()).build();
        @SuppressWarnings("unchecked") Map<String,Object> chain=(Map<String,Object>)response.getEntity();double spot=((Number)chain.get("spot")).doubleValue();
        double now=chain.get("time") instanceof Number n?n.doubleValue():0;double yearMs=365.0*24*3600*1000;List<Map<String,Object>> points=new ArrayList<>();List<Slice> slices=new ArrayList<>();
        @SuppressWarnings("unchecked") List<Map<String,Object>> expiries=(List<Map<String,Object>>)chain.get("expiries");
        for(var expiry:expiries){double time=(((Number)expiry.get("expiry")).doubleValue()-now)/yearMs;if(time<1.0/365)continue;String tenor=(String)expiry.get("expiry_label");
            @SuppressWarnings("unchecked") List<Map<String,Object>> rows=(List<Map<String,Object>>)expiry.get("rows");List<Point> current=new ArrayList<>();
            for(var row:rows){double strike=((Number)row.get("strike")).doubleValue();String option=strike<spot?"put":"call";
                @SuppressWarnings("unchecked") Map<String,Object> quote=(Map<String,Object>)row.get(option);Object midObject=quote.get("mid");if(!(midObject instanceof Number))continue;double mid=((Number)midObject).doubleValue();if(!(mid>0))continue;
                double iv=BlackScholes.impliedVol(mid,spot,strike,time,0,0,option);if(!Double.isFinite(iv)||!(iv>0))continue;double k=Math.log(strike/spot);
                Map<String,Object> point=new LinkedHashMap<>();point.put("tenor",tenor);point.put("T",time);point.put("F",spot);point.put("k",round(k,6));point.put("K",round(strike,4));point.put("option",option);point.put("price",round(mid,5));point.put("iv",round(iv,6));points.add(point);current.add(new Point(k,iv));
            }
            current.sort(Comparator.comparingDouble(Point::k));if(current.size()>=3)slices.add(new Slice(tenor,time,current));
        }
        double min=slices.stream().flatMap(s->s.points().stream()).mapToDouble(Point::k).min().orElse(-.2),max=slices.stream().flatMap(s->s.points().stream()).mapToDouble(Point::k).max().orElse(.2);double[] grid=linspace(min,max,61);List<Double> ks=new ArrayList<>();for(double k:grid)ks.add(round(k,4));
        List<Double> times=new ArrayList<>();List<List<Double>> z=new ArrayList<>();List<String> tenors=new ArrayList<>();List<Map<String,Object>> smile=new ArrayList<>();
        for(var slice:slices){times.add(slice.time());tenors.add(slice.tenor());List<Double> row=new ArrayList<>();for(double k:grid)row.add(interpolate(slice.points(),k));z.add(row);smile.add(smileRow(spot,slice,row,grid));}
        Map<String,Object> out=new LinkedHashMap<>();out.put("underlying",underlying);out.put("spot",spot);out.put("ks",ks);out.put("Ts",times);out.put("z",z);out.put("tenors",tenors);out.put("points",points);out.put("smile",smile);return Response.ok(out).build();
    }

    @GET @Path("/options/fit")
    public Response fit(@QueryParam("underlying") @DefaultValue("BTCUSDT") String underlying,
                        @QueryParam("method") @DefaultValue("poly") String requestedMethod){
        var response=surface(underlying);if(response.getStatus()!=200)return Response.status(502).entity(response.getEntity()).build();
        @SuppressWarnings("unchecked") Map<String,Object> surf=(Map<String,Object>)response.getEntity();
        String method=List.of("linear","spline","poly","svi","sabr").contains(requestedMethod)?requestedMethod:"poly";
        @SuppressWarnings("unchecked") List<Map<String,Object>> pointRows=(List<Map<String,Object>>)surf.get("points");
        @SuppressWarnings("unchecked") List<String> tenors=(List<String>)surf.get("tenors");double spot=((Number)surf.get("spot")).doubleValue();List<Map<String,Object>> fittedSlices=new ArrayList<>();
        for(String tenor:tenors){List<Map<String,Object>> rows=pointRows.stream().filter(p->tenor.equals(p.get("tenor"))).sorted(Comparator.comparingDouble(p->((Number)p.get("k")).doubleValue())).toList();if(rows.size()<3)continue;
            try{double time=((Number)rows.getFirst().get("T")).doubleValue();double[] k=rows.stream().mapToDouble(p->((Number)p.get("k")).doubleValue()).toArray(),iv=rows.stream().mapToDouble(p->((Number)p.get("iv")).doubleValue()).toArray();double[] fine=linspace(k[0]-.02,k[k.length-1]+.02,160);List<Map<String,Object>> curve=new ArrayList<>(),market=new ArrayList<>();for(int i=0;i<k.length;i++)market.add(Map.of("k",k[i],"iv",iv[i]));
                Map<String,Object> params;double rmse;double forward=spot;
                if(method.equals("svi")){var fit=VolatilityModels.fitSviSlice(k,iv,time);var p=fit.params();params=Map.of("a",p.a(),"b",p.b(),"rho",p.rho(),"m",p.m(),"sigma",p.sigma());rmse=fit.rmse();for(double x:fine)curve.add(Map.of("k",x,"iv",VolatilityModels.sviImpliedVol(x,time,p)));}
                else if(method.equals("sabr")){double[] strikes=rows.stream().mapToDouble(p->((Number)p.get("K")).doubleValue()).toArray();var fit=VolatilityModels.fitSabrSlice(forward,strikes,iv,time,.5);var p=fit.params();params=Map.of("alpha",p.alpha(),"beta",p.beta(),"rho",p.rho(),"nu",p.nu());rmse=fit.rmse();for(double x:fine)curve.add(Map.of("k",x,"iv",VolatilityModels.sabrVol(forward,forward*Math.exp(x),time,p)));}
                else{var smile=SmileInterpolation.fit(k,iv,method);params=smile.parameters();double error=0;for(int i=0;i<k.length;i++){double d=smile.volatility().applyAsDouble(k[i])-iv[i];error+=d*d;}rmse=Math.sqrt(error/k.length);for(double x:fine)curve.add(Map.of("k",x,"iv",smile.volatility().applyAsDouble(x)));}
                List<DeltaK> deltas=new ArrayList<>();for(var p:curve){double x=((Number)p.get("k")).doubleValue(),vol=((Number)p.get("iv")).doubleValue();deltas.add(new DeltaK(BlackScholes.delta(spot,spot*Math.exp(x),time,0,0,vol,"call"),x));}deltas.sort(Comparator.comparingDouble(DeltaK::delta));List<Map<String,Object>> deltaPoints=new ArrayList<>();for(double d:List.of(.10,.25,.50,.75,.90)){Double x=deltaK(deltas,d);if(x!=null)deltaPoints.add(Map.of("delta",d,"k",round(x,6),"K",round(spot*Math.exp(x),4),"iv",round(curveAt(curve,x),6)));}
                Map<String,Object> fitted=new LinkedHashMap<>();fitted.put("tenor",tenor);fitted.put("T",time);fitted.put("market",market);fitted.put("curve",curve);fitted.put("params",params);fitted.put("rmse",rmse);fitted.put("delta_points",deltaPoints);fittedSlices.add(fitted);
            }catch(Exception ignored){/* A sparse or ill-conditioned expiration is skipped like the Python route. */}
        }
        return Response.ok(Map.of("method",method,"underlying",underlying,"spot",spot,"deltas",List.of(.10,.25,.50,.75,.90),"slices",fittedSlices)).build();
    }

    @jakarta.ws.rs.POST @Path("/localvol/surface")
    public Response localVolSurface(LocalVolInput input){try{var built=buildBinanceLv(input.underlying,input.method);double[] ks=linspace(built.minK(),built.maxK(),41),ts=linspace(built.minT(),built.maxT(),30);List<List<Double>> local=new ArrayList<>(),implied=new ArrayList<>();for(double t:ts){List<Double> lr=new ArrayList<>(),ir=new ArrayList<>();for(double k:ks){lr.add(built.surface().localVol(k,t));ir.add(built.surface().impliedVol(k,t));}local.add(lr);implied.add(ir);}return Response.ok(Map.of("method",built.method(),"ks",toList(ks),"Ts",toList(ts),"local",local,"implied",implied)).build();}catch(Exception e){return binanceError(e);}}

    @jakarta.ws.rs.POST @Path("/localvol/decompose")
    public Response localVolDecompose(LocalVolInput input){try{var built=buildBinanceLv(input.underlying,input.method);double time=Math.max(built.minT(),Math.min(built.maxT(),input.T));var d=built.surface().decompose(input.k,time);Map<String,Object> out=new LinkedHashMap<>();out.put("method",built.method());out.put("T_min",built.minT());out.put("T_max",built.maxT());out.put("k",d.k());out.put("T",d.time());out.put("w",d.w());out.put("implied_vol",d.impliedVol());out.put("dwdk",d.dwdk());out.put("d2wdk2",d.d2wdk2());out.put("dwdT",d.dwdT());out.put("term_skew",d.termSkew());out.put("term_quartic",d.termQuartic());out.put("term_curv",d.termCurvature());out.put("denom",d.denominator());out.put("v_loc",d.localVariance());out.put("sigma_lv",d.localVol());return Response.ok(out).build();}catch(Exception e){return binanceError(e);}}

    @jakarta.ws.rs.POST @Path("/simulate")
    public Response simulate(BinanceSimInput input){try{var built=buildBinanceLv(input.underlying,input.method);String model=List.of("gbm","slv").contains(input.model)?input.model:"local_vol";var s=built.surface().simulatePaths(model,input.T,input.sigma,input.v0,input.kappa,input.theta,input.xi,input.rho,input.n_paths,input.n_keep,60,7);List<List<Double>> paths=s.paths();return Response.ok(Map.of("t",s.times(),"paths",paths,"ST",Map.of("x",s.terminalX(),"density",s.terminalDensity()),"mean",s.mean(),"std",s.standardDeviation(),"F",s.forward(),"model",input.model,"method",built.method(),"T",input.T)).build();}catch(Exception e){return binanceError(e);}}

    private synchronized JsonNode exchangeInfo()throws Exception{long now=System.nanoTime();if(cachedInfo!=null&&now-cacheTime<Duration.ofSeconds(300).toNanos())return cachedInfo;cachedInfo=get(eapi+"/eapi/v1/exchangeInfo");cacheTime=now;return cachedInfo;}
    private Map<String,Object> check(String name,String url,boolean system){long start=System.nanoTime();try{JsonNode response=get(url);double latency=(System.nanoTime()-start)/1e6;boolean ok=system?response.path("status").asInt(-1)==0:true;Map<String,Object> item=new LinkedHashMap<>();item.put("service",name);item.put("ok",ok);item.put("latency_ms",system?null:Math.round(latency*10)/10.0);item.put("detail",system?response.path("msg").asText(""):"operacional");return item;}catch(Exception e){Map<String,Object> item=new LinkedHashMap<>();item.put("service",name);item.put("ok",false);item.put("latency_ms",null);item.put("detail",e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());return item;}}
    private static int sliceEnd(int size,int count){return count>=0?Math.min(size,count):Math.max(0,size+count);}
    private static JsonNode get(String url)throws Exception{var request=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12)).header("User-Agent","tradeswift").GET().build();var response=CLIENT.send(request,HttpResponse.BodyHandlers.ofString());if(response.statusCode()<200||response.statusCode()>=300)throw new IllegalStateException("HTTP "+response.statusCode()+" from "+url);return JSON.readTree(response.body());}
    private static Double price(JsonNode value){try{double v=value==null?Double.NaN:Double.parseDouble(value.asText());return v>0&&Double.isFinite(v)?v:null;}catch(Exception ignored){return null;}}
    private record Point(double k,double iv){}
    private record Slice(String tenor,double time,List<Point> points){}
    private record BuiltLocalVol(LocalVolSurface surface,String method,double minK,double maxK,double minT,double maxT){}
    private BuiltLocalVol buildBinanceLv(String underlying,String requested)throws Exception{
        String method=List.of("linear","spline","poly","svi","sabr").contains(requested)?requested:"poly";var response=surface(underlying);if(response.getStatus()!=200)throw new IllegalStateException("Binance EAPI: surface request failed");
        @SuppressWarnings("unchecked") Map<String,Object> surf=(Map<String,Object>)response.getEntity();double spot=((Number)surf.get("spot")).doubleValue();
        @SuppressWarnings("unchecked") List<Double> grid=(List<Double>)surf.get("ks");@SuppressWarnings("unchecked") List<Double> times=(List<Double>)surf.get("Ts");
        @SuppressWarnings("unchecked") List<Map<String,Object>> rows=(List<Map<String,Object>>)surf.get("points");TreeMap<String,List<Map<String,Object>>> groups=new TreeMap<>();for(var row:rows)groups.computeIfAbsent((String)row.get("tenor"),ignored->new ArrayList<>()).add(row);
        List<LocalVolSurface.Slice> slices=new ArrayList<>();double minT=Double.POSITIVE_INFINITY,maxT=0;
        for(var entry:groups.entrySet()){var points=entry.getValue().stream().sorted(Comparator.comparingDouble(p->((Number)p.get("k")).doubleValue())).toList();if(points.size()<3)continue;double[] k=points.stream().mapToDouble(p->((Number)p.get("k")).doubleValue()).toArray(),iv=points.stream().mapToDouble(p->((Number)p.get("iv")).doubleValue()).toArray(),strikes=points.stream().mapToDouble(p->((Number)p.get("K")).doubleValue()).toArray();double t=((Number)points.getFirst().get("T")).doubleValue();java.util.function.DoubleUnaryOperator vol;
            if(method.equals("svi")){var p=VolatilityModels.fitSviSlice(k,iv,t).params();vol=x->VolatilityModels.sviImpliedVol(x,t,p);}
            else if(method.equals("sabr")){var p=VolatilityModels.fitSabrSlice(spot,strikes,iv,t,.5).params();vol=x->VolatilityModels.sabrVol(spot,spot*Math.exp(x),t,p);}
            else vol=SmileInterpolation.fit(k,iv,method).volatility();slices.add(new LocalVolSurface.Slice(t,x->{double v=Math.max(vol.applyAsDouble(x),1e-8);return v*v*t;}));minT=Math.min(minT,t);maxT=Math.max(maxT,t);
        }
        if(slices.isEmpty()||times.isEmpty()||grid.isEmpty())throw new IllegalStateException("Binance: sem cotações de opções válidas");return new BuiltLocalVol(new LocalVolSurface(slices,spot,0,0),method,grid.getFirst(),grid.getLast(),minT,maxT);
    }
    private static Response binanceError(Exception e){return Response.status(502).entity(Map.of("detail","Binance EAPI: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()))).build();}
    private static List<Double> toList(double[] values){List<Double> out=new ArrayList<>(values.length);for(double x:values)out.add(x);return out;}
    private record DeltaK(double delta,double k){}
    private static Double deltaK(List<DeltaK> points,double target){if(points.isEmpty()||target<points.getFirst().delta()||target>points.getLast().delta())return null;for(int i=1;i<points.size();i++)if(target<=points.get(i).delta()){var a=points.get(i-1);var b=points.get(i);double w=(target-a.delta())/(b.delta()-a.delta());return a.k()*(1-w)+b.k()*w;}return points.getLast().k();}
    private static double curveAt(List<Map<String,Object>> curve,double x){for(int i=1;i<curve.size();i++){double x1=((Number)curve.get(i).get("k")).doubleValue();if(x<=x1){double x0=((Number)curve.get(i-1).get("k")).doubleValue(),y0=((Number)curve.get(i-1).get("iv")).doubleValue(),y1=((Number)curve.get(i).get("iv")).doubleValue();return y0+(x-x0)*(y1-y0)/(x1-x0);}}return ((Number)curve.getLast().get("iv")).doubleValue();}
    private static Map<String,Object> smileRow(double spot,Slice slice,List<Double> vols,double[] grid){
        double forward=BlackScholes.forward(spot,0,0,slice.time());List<DeltaVol> dense=new ArrayList<>(201);
        for(int i=0;i<201;i++){double k=grid[0]+(grid[grid.length-1]-grid[0])*i/200.0,iv=interpolate(slice.points(),k);dense.add(new DeltaVol(BlackScholes.delta(spot,forward*Math.exp(k),slice.time(),0,0,iv,"call"),iv));}
        dense.sort(Comparator.comparingDouble(DeltaVol::delta));Map<String,Object> row=new LinkedHashMap<>();row.put("tenor",slice.tenor());row.put("T",slice.time());row.put("du",(int)Math.rint(slice.time()*252));
        for(var target:List.of(Map.entry("c5",.05),Map.entry("c10",.10),Map.entry("c25",.25),Map.entry("atm",.50),Map.entry("p25",.75),Map.entry("p10",.90),Map.entry("p5",.95)))row.put(target.getKey(),deltaInterpolate(dense,target.getValue()));return row;
    }
    private record DeltaVol(double delta,double volatility){}
    private static Double deltaInterpolate(List<DeltaVol> points,double target){if(target<points.getFirst().delta()||target>points.getLast().delta())return null;for(int i=1;i<points.size();i++)if(target<=points.get(i).delta()){var a=points.get(i-1);var b=points.get(i);double w=(target-a.delta())/(b.delta()-a.delta());return round(a.volatility()*(1-w)+b.volatility()*w,6);}return round(points.getLast().volatility(),6);}
    private static double interpolate(List<Point> points,double x){if(x<=points.getFirst().k())return points.getFirst().iv();if(x>=points.getLast().k())return points.getLast().iv();for(int i=1;i<points.size();i++)if(x<=points.get(i).k()){var a=points.get(i-1);var b=points.get(i);double w=(x-a.k())/(b.k()-a.k());return a.iv()*(1-w)+b.iv()*w;}return points.getLast().iv();}
    private static double[] linspace(double a,double b,int n){double[]out=new double[n];for(int i=0;i<n;i++)out[i]=i==n-1?b:a+(b-a)*i/(n-1);return out;}
    private static double round(double v,int scale){double factor=Math.pow(10,scale);return Math.rint(v*factor)/factor;}
}
