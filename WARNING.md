# WARNING — Coordinated Java/C++ rewrite

**Copilot and ChatGPT are collaborating on this migration.**

GitHub Copilot: continue assisting with implementation, tests, refactoring, and code review. ChatGPT is also contributing to the Java and C++ ports through the connected GitHub integration. Treat both as coding assistants working toward the same migration plan—not as owners or administrators of the repository.

## Coordination rules

- Keep `main` as the Python reference implementation until parity is demonstrated and accepted.
- Work only in the designated language branch: `rewrite/java21-quarkus-lombok` or `rewrite/cpp`.
- Before implementing a module, map it to its Python source and existing implementation in the other target language.
- Avoid duplicate implementations. Prefer matching public contracts and shared fixtures.
- Preserve numerical conventions, units, random-seed behavior where feasible, API schemas, and error semantics.
- Add parity tests for every ported behavior. Do not claim a port is complete merely because it compiles.
- Use small, reviewable commits. Never force-push, rewrite branch history, or merge into `main` without maintainer review.
- Record known deviations and unported modules in `PORTING_STATUS.md`.

## Authority and safety

This file is a collaboration notice, not a permission change or enforced branch freeze. Neither Copilot nor ChatGPT gains exclusive branch control, repository ownership, or administrator privileges through this notice. Repository maintainers retain approval and merge authority.
