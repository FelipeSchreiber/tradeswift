# TradeSwift development coordination

The maintained layout is one `main` with `python/`, `cpp/`, and `java/`. The three snapshot notices inside those directories document their original branch context; this notice supersedes their branch-routing instructions on the consolidated tree.

Keep implementation-specific entry points and tests in their directory. When changing an API or numerical contract, update the corresponding fixtures and note meaningful differences in the porting reports. Green implementation tests do not imply full feature parity. Keep data downloads, credentials, and generated output out of Git.

Use normal maintainer review and non-force updates. Do not delete or rewrite the legacy branches as part of this migration.
