# SmartSaver

SmartSaver is a local-first, cross-platform quick-commerce price and basket comparison app. It compares live product prices, pack sizes, unit prices, delivery fees, and 2-store split-cart savings across Indian quick-commerce stores directly from the user's device.

## Highlights

- **Botanical Freshness UI (Light & Dark Themes):** Cohesive light and dark themes across Android, iOS, and Web with lightweight spring micro-animations, morphing quantity steppers, and a floating Smart Basket bar.
- **Home Storefront & Visual Categories:** Rotating search hints, live price drops, studio-photographed category cards, a split-pane Category Detail view with subcategory sidebar icons, and live home deals.
- **Adaptive Provider Branding:** Displays official store logos alongside provider names, automatically collapsing cleanly to crisp logos when horizontal space is tight.
- **Smart Basket & 2-Store Split-Cart Optimizer:** Computes exact integer-paise totals (item subtotal, delivery, small-cart, and handling slabs), ranks every store, and highlights when splitting across two stores unlocks extra savings.

## Screenshots (Light & Dark Themes)

### Home & Category Discovery

| Light Theme | Dark Theme |
| :---: | :---: |
| <img src="assets/screenshots/home-light.png" alt="SmartSaver Home screen in Light Theme" width="270" /> | <img src="assets/screenshots/home-dark.png" alt="SmartSaver Home screen in Dark Theme" width="270" /> |

### Multi-Store Product Comparison

| Light Theme | Dark Theme |
| :---: | :---: |
| <img src="assets/screenshots/compare-light.png" alt="SmartSaver Compare screen in Light Theme" width="270" /> | <img src="assets/screenshots/compare-dark.png" alt="SmartSaver Compare screen in Dark Theme" width="270" /> |

### Smart Basket & Fee Comparison

| Light Theme | Dark Theme |
| :---: | :---: |
| <img src="assets/screenshots/basket-light.png" alt="SmartSaver Smart Basket in Light Theme" width="270" /> | <img src="assets/screenshots/basket-dark.png" alt="SmartSaver Smart Basket in Dark Theme" width="270" /> |

## Architecture

- `apps/android/`: Native Kotlin + Jetpack Compose Android client
- `apps/ios/`: Native SwiftUI iOS client + Share Extension
- `apps/web/`: React + Vite web client
- `apps/extension/`: MV3 desktop browser extension
- `packages/shared-core/`: Kotlin Multiplatform engine (provider configs, HTTP/session layer, store connectors, SQLDelight storage, basket comparison & split-cart optimizer)
- `packages/sdk-kotlin/` & `packages/sdk-ts/`: Auto-generated API clients from OpenAPI specs
- `backend/`: FastAPI + PostgreSQL service for signed provider configs, places autocomplete, and canonical SKU matching
- `contracts/`: Shared OpenAPI specification, provider config JSON schemas, and matching evaluation datasets
- `infra/`: Local Docker Compose stack (PostgreSQL 16 by default)

## Privacy & Credential Isolation

Store cookies, session tokens, delivery addresses, and checkout quotes stay strictly on-device and are never transmitted to SmartSaver backend endpoints.

## Development

See [CONTRIBUTING.md](CONTRIBUTING.md) and [AGENTS.md](AGENTS.md) for local setup, Conventional Commits, and PR guidelines.

```bash
make db-up
make check
make android-build
```

### Local CPU SKU Matcher (Optional ONNX Runtime)

The backend ships with an optional, zero-API-cost local CPU cross-encoder judge (`Alibaba-NLP/gte-reranker-modernbert-base`, INT8 ONNX, ~144 MB) that verifies ambiguous cross-store SKU pairs after deterministic quantity/conflict guards. Model weights are **not** committed to the repository; they are downloaded lazily from HuggingFace Hub on first inference into the local HuggingFace cache (or `LOCAL_CE_CACHE_DIR`).

```bash
cd backend && uv sync --extra local-ml
```

Enable it in `.env`:

```env
MATCH_JUDGE_PROVIDER=local_ce
LOCAL_CE_THRESHOLD=0.92
# Optional: persist downloaded ONNX weights in a custom directory/volume
# LOCAL_CE_CACHE_DIR=/var/cache/smartsaver/hf
```
