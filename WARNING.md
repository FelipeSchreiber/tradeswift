# WARNING — Rewrite workstream freeze and ownership notice

**Status: ACTION REQUIRED — HUMAN ACKNOWLEDGEMENT**

This repository is undergoing a coordinated Python-to-Java/C++ rewrite. The current rewrite branches are incomplete and must not be treated as production-parity replacements for the Python implementation.

## Immediate instructions

1. **Pause independent rewrite activity** on `rewrite/java21-quarkus-lombok` and `rewrite/cpp` until the parity inventory and migration plan have been reviewed.
2. Do not let Copilot, automated agents, or contributors independently generate, overwrite, rebase, force-push, or merge rewrite code during that pause.
3. Do not delete or modify the Python implementation on `main`; it remains the reference implementation until each replacement module has demonstrated behavioral parity.
4. Preserve existing branch history. Integrate changes through reviewed commits and pull requests. Do not force-push.
5. Before resuming parallel work, agree on module ownership, interfaces, numerical conventions, test fixtures, and acceptance criteria.

## Rewrite workstream responsibility

The rewrite workstream is being coordinated through the connected GitHub integration available to the assistant. The assistant will act as the technical implementation lead for the requested audit and migration tasks **within the permissions granted by the connected GitHub account**.

This notice does **not** grant repository, organization, branch-protection, or administrative privileges. It does not change GitHub permissions, disable Copilot, block contributors, cancel workflows, or establish legal ownership or exclusive control of any branch. A repository administrator or authorized maintainer must enforce the requested freeze and confirm who is responsible for branch approvals.

## Required completion criteria

A language port is not complete merely because a corresponding class or endpoint exists. Each migrated module must have:

- A documented mapping to its Python source module and public API.
- Equivalent mathematical definitions, units, conventions, edge-case behavior, and error handling.
- Deterministic parity tests against shared fixtures, including numerical tolerances where applicable.
- Integration tests for API contracts, persistence/data dependencies, and execution paths.
- Build and test results from the target toolchain and supported runtime.
- A documented disposition for functionality intentionally excluded from the rewrite.

## Source-of-truth policy

Until parity is demonstrated and accepted, `main` is the source of truth. Java and C++ branches are migration workspaces, not drop-in replacements.

**Do not interpret this file as proof that a freeze has been technically enforced.** Verify branch protections, workflow permissions, and contributor coordination in GitHub.
