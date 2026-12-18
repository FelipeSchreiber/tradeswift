# Bloomberg BQuant adapter

Run the exporter **inside an entitled Bloomberg BQuant Python kernel** using Bloomberg's `bql` and the bundled pandas. TradeSwift itself does not need Python, `blpapi`, a Terminal credential, or a Bloomberg connection. This is a one-way historical batch workflow, not real-time quotes or a hosted Bloomberg proxy.

Before exporting, confirm your Bloomberg data agreement permits local export and the intended destination. Use only approved storage and recipients. Never commit generated vendor data or share it over a public TradeSwift endpoint. The exporter adds no network listener and never forwards Bloomberg credentials. It does not work around session mismatches or permission errors.

From the repository checkout **inside BQuant**, for a ticker to which the account has access:

```python
%run integrations/bquant_export.py --symbol "AAPL US Equity" --start 2025-01-02 --end 2025-02-28 --output /approved/private/aapl-ohlc.csv --allow-licensed-export
```

Use an existing private directory; the exporter will not overwrite an existing file. BQL queries `px_open`, `px_high`, `px_low`, and `px_last` for one security, with Bloomberg's configured currency/adjustment conventions. It sorts and joins by DATE, skips all-empty dates, and rejects partial, duplicate, inconsistent or non-positive OHLC bars. It does not backfill missing observations or infer currency conversions or adjustments. Validate field availability and conventions for the ticker before using the bars in analysis.

When your agreement permits downstream ingestion, use the generated `date,O,H,L,C` CSV with the existing native signal pipeline. Run **one** of the following on the corresponding branch; use a new output directory:

```sh
# rewrite/cpp, after building the branch's indicator-signals binary:
./build/indicator-signals aapl /approved/private/aapl-ohlc.csv build/aapl-signals

# rewrite/java21-quarkus-lombok, after packaging the project:
java -cp 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*' com.tradeswift.indicators.IndicatorSignals aapl /approved/private/aapl-ohlc.csv target/aapl-signals
```

Tests use synthetic mocked BQL responses and require pandas but do not import Bloomberg's SDK: `python -m unittest integrations.test_bquant_export`. Successful synthetic tests do not verify any live data entitlements. For `403` or session mismatch, check your active account and request access through Bloomberg support rather than pointing the adapter at an arbitrary host.

References: [Bloomberg BQuant](https://bloomberg.com/professional/product/bquant) and [Bloomberg BQL Object Model](https://professional.content.cirrus.bloomberg.com/professional2023/insights/webinar/beyond-excel-mastering-bql-with-python-for-smarter-analysis/).

