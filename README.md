# SmartSaver

SmartSaver is a local-first, cross-platform quick-commerce price and basket comparison app. It compares product prices, pack sizes, unit prices, and full-basket checkout quotes across quick-commerce stores directly from the user's device.

## Architecture

- `apps/android/`: Native Kotlin + Jetpack Compose Android client
- `packages/shared-core/`: Kotlin Multiplatform engine (provider configs, HTTP/session layer, store connectors, SQLDelight storage, basket comparison)
- `packages/sdk-kotlin/`: Auto-generated Kotlin API client from OpenAPI specs
- `backend/`: FastAPI + PostgreSQL service for signed provider configs and canonical SKU matching
- `contracts/`: Shared OpenAPI specification, provider config JSON schemas, and matching evaluation datasets
- `infra/`: Local Docker Compose stack (PostgreSQL 16 by default)

## Privacy & Credential Isolation

Store cookies, session tokens, addresses, and checkout quotes stay on-device and are never sent to the SmartSaver backend.

## Development

See [CONTRIBUTING.md](CONTRIBUTING.md) and [AGENTS.md](AGENTS.md) for local setup, Conventional Commits, and PR guidelines.

```bash
make db-up
./gradlew --version
```
