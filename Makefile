COMPOSE_FILE := infra/docker-compose.yml

.PHONY: db-up db-down backend-dev backend-test verify-configs gen-contracts mobile-test android-build check

db-up:
	docker compose -f $(COMPOSE_FILE) up -d --wait postgres

db-down:
	docker compose -f $(COMPOSE_FILE) down

backend-dev:
	cd backend && uv run uvicorn app.main:app --reload --host 0.0.0.0 --port 8000

backend-test:
	@if [ -f backend/pyproject.toml ]; then \
		cd backend && uv run ruff check . && uv run mypy app && uv run pytest; \
	else \
		echo "backend/ not initialized yet; skipping backend-test"; \
	fi

verify-configs:
	@if [ -f scripts/verify-configs.py ]; then \
		python3 scripts/verify-configs.py; \
	else \
		echo "scripts/verify-configs.py not present yet; skipping verify-configs"; \
	fi

gen-contracts:
	@if [ -f scripts/export-openapi.sh ]; then \
		bash scripts/export-openapi.sh; \
	else \
		echo "scripts/export-openapi.sh not present yet; skipping OpenAPI export"; \
	fi
	@if [ -f scripts/gen-kotlin-sdk.sh ]; then \
		bash scripts/gen-kotlin-sdk.sh; \
	else \
		echo "scripts/gen-kotlin-sdk.sh not present yet; skipping Kotlin SDK codegen"; \
	fi

mobile-test:
	@if [ -f packages/shared-core/build.gradle.kts ]; then \
		./gradlew :packages:shared-core:jvmTest; \
	else \
		echo "packages/shared-core not initialized yet; skipping mobile-test"; \
	fi

android-build:
	@if [ -f apps/android/build.gradle.kts ]; then \
		./gradlew :apps:android:assembleDebug; \
	else \
		echo "apps/android not initialized yet; skipping android-build"; \
	fi

check: verify-configs backend-test mobile-test
