# AGENTS.md

Repository rules for humans and automated coding agents working in SmartSaver.

## Non-Negotiable Rules

1. **Never hand-edit generated SDKs.** Do not manually edit anything under `packages/sdk-*`. Regenerate via `make gen-contracts` after updating the backend OpenAPI schema.
2. **Strict credential and data isolation.** Never transmit third-party store cookies, auth tokens, session headers, user delivery addresses, or `CartQuote` payloads to SmartSaver backend endpoints. Store interactions run on-device.
3. **Never commit `/docs/` or reference third-party competitors.** `/docs/` contains local-only notes and must remain gitignored (`git ls-files docs/` must always be empty). Do not mention third-party competitor products, teardown references, or local machine paths in code, comments, docs, commits, or PR descriptions.
4. **Never commit secrets.** Do not commit `.env`, API keys, keystores (`*.jks`, `*.keystore`), or `local.properties`.
5. **Conventional Commits PR workflow.** Every change after the initial `main` bootstrap goes on a dedicated branch `<type>/<pr-id>-<short-slug>` with Conventional Commits 1.0.0 headers (`<type>(<scope>): <imperative lowercase summary>`) and a PR targeting `main`.
6. **Verify before pushing.** Run `make check` (or the relevant targets for your slice) before pushing. Confirm `git ls-files docs/` is empty before every push.

## Allowed Commit Types and Scopes

- Types: `feat`, `fix`, `chore`, `docs`, `refactor`, `test`, `ci`, `perf`, `build`
- Scopes: `repo`, `contracts`, `configs`, `backend`, `matching`, `sdk`, `shared-core`, `connectors`, `android`, `ios`, `extension`, `web`, `infra`, `ci`

## Key Commands

- `make db-up` / `make db-down`: start/stop local PostgreSQL 16
- `make backend-dev`: run FastAPI backend locally
- `make backend-test`: run backend lint, type checks, and tests
- `make verify-configs`: validate provider JSON configs against schema
- `make gen-contracts`: export OpenAPI schema and regenerate Kotlin SDK
- `make mobile-test`: run shared-core unit tests
- `make android-build`: build Android debug APK
- `make check`: run all applicable repository checks
