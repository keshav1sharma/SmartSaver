# Contributing to SmartSaver

## Prerequisites

- Git and GitHub CLI (`gh`)
- Docker Desktop / Docker Engine with Compose v2
- OpenJDK 17 (for Gradle / Kotlin / Android)
- Node 22.x and `pnpm` (for OpenAPI codegen)
- Python 3.12 with `uv` 0.6+ (for `backend/`)
- Android SDK API 35 + Build-Tools 35.0.0 at `$ANDROID_HOME` (for `apps/android/`)

## Branching & Pull Requests

Every change goes through a dedicated feature branch and Pull Request against `main`:

- Branch format: `<type>/<pr-id>-<short-kebab-slug>`
  - Example: `feat/pr-02-provider-configs-and-contracts`
- One scoped feature slice per branch and PR (squash-merged to `main`).
- Complete `.github/pull_request_template.md` on every PR.

## Conventional Commits 1.0.0

PR titles and commit headers must follow:

```text
<type>(<scope>): <imperative lowercase summary>
```

- Max header length: 72 characters
- Allowed types: `feat`, `fix`, `chore`, `docs`, `refactor`, `test`, `ci`, `perf`, `build`
- Allowed scopes: `repo`, `contracts`, `configs`, `backend`, `matching`, `sdk`, `shared-core`, `connectors`, `android`, `ios`, `extension`, `web`, `infra`, `ci`

## Local Verification

```bash
make db-up
./gradlew --version
make check
```

Before pushing, verify `/docs/` is untracked:

```bash
git ls-files docs/
```
