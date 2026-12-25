#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUTPUT_PATH="${REPO_ROOT}/contracts/openapi.yaml"

mkdir -p "$(dirname "${OUTPUT_PATH}")"

cd "${REPO_ROOT}/backend"
uv run python -c '
import sys
import yaml
from pathlib import Path
from app.main import app

schema = app.openapi()
output = Path(sys.argv[1])
output.write_text(yaml.safe_dump(schema, sort_keys=False), encoding="utf-8")
version = schema.get("openapi", "3.1.0")
print(f"Exported OpenAPI {version} schema to {output}")
' "${OUTPUT_PATH}"
