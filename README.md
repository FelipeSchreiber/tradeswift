# TradeSwift — Java rewrite (initial batch)

This is a **partial** Java 21 / Quarkus rewrite. Only `GET /api/health`
and `GET /api/defaults` are implemented. Scalar Black-Scholes pricing and
Greeks are available as numerical primitives but are not exposed through the
API. Other API routes, calculations, and integrations are not implemented; the
existing frontend cannot yet work as a complete application. The original
implementation remains on `main`.
No Python runtime is required for this Java service.
For these routes, trailing slashes redirect and CORS permits the original
frontend origins `http://localhost:5173` and `http://127.0.0.1:5173`.

## Build, test and run

With JDK 21 and Maven installed:

```sh
mvn test
mvn package
java -jar target/quarkus-app/quarkus-run.jar
```

The service listens on port 8001:

```sh
curl http://localhost:8001/api/health
curl http://localhost:8001/api/defaults
```

## Docker

Build the application first with `mvn package`, then:

```sh
docker build -t tradeswift-java .
docker run --rm -p 8001:8001 tradeswift-java
```

The market defaults are simulated inputs, not live market data.
