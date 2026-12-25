#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUTPUT_PATH="${REPO_ROOT}/contracts/openapi.yaml"

mkdir -p "$(dirname "${OUTPUT_PATH}")"

if ! command -v uv >/dev/null 2>&1; then
  python3 -m pip install --disable-pip-version-check -q "uv>=0.6,<0.7"
fi

cd "${REPO_ROOT}/backend"
uv run --frozen python -c '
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
