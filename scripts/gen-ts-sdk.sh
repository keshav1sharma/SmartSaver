#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SPEC_PATH="${REPO_ROOT}/contracts/openapi.yaml"
OUTPUT_DIR="${REPO_ROOT}/packages/sdk-ts"

if [ ! -f "${SPEC_PATH}" ]; then
  echo "OpenAPI spec not found at ${SPEC_PATH}" >&2
  exit 1
fi

if [ ! -x "${REPO_ROOT}/node_modules/.bin/openapi-generator-cli" ]; then
  if command -v pnpm >/dev/null 2>&1; then
    (cd "${REPO_ROOT}" && pnpm --config.package-manager-strict=false install --no-frozen-lockfile)
  else
    echo "pnpm is required to install @openapitools/openapi-generator-cli" >&2
    exit 1
  fi
fi

mkdir -p "${OUTPUT_DIR}"
find "${OUTPUT_DIR}" -mindepth 1 -maxdepth 1 ! -name node_modules -exec rm -rf {} +

"${REPO_ROOT}/node_modules/.bin/openapi-generator-cli" generate \
  -i "${SPEC_PATH}" \
  -g typescript-fetch \
  -o "${OUTPUT_DIR}" \
  --additional-properties=supportsES6=true,typescriptThreePlus=true,withInterfaces=true,modelPropertyNaming=original \
  --global-property=apiTests=false,modelTests=false,apiDocs=false,modelDocs=false \
  --skip-validate-spec

rm -rf \
  "${OUTPUT_DIR}/.openapi-generator" \
  "${OUTPUT_DIR}/.openapi-generator-ignore" \
  "${OUTPUT_DIR}/git_push.sh" \
  "${OUTPUT_DIR}/README.md"

cat > "${OUTPUT_DIR}/package.json" <<'EOF'
{
  "name": "@smartsaver/sdk-ts",
  "version": "0.1.0",
  "private": true,
  "type": "module",
  "main": "./dist/index.js",
  "types": "./dist/index.d.ts",
  "exports": {
    ".": {
      "types": "./dist/index.d.ts",
      "import": "./dist/index.js"
    }
  },
  "scripts": {
    "build": "tsc -p tsconfig.json"
  },
  "devDependencies": {
    "typescript": "^5.7.2"
  }
}
EOF

cat > "${OUTPUT_DIR}/.gitignore" <<'EOF'
dist/
EOF

cat > "${OUTPUT_DIR}/tsconfig.json" <<'EOF'
{
  "compilerOptions": {
    "target": "ES2022",
    "module": "ESNext",
    "moduleResolution": "Bundler",
    "lib": ["ES2022", "DOM"],
    "declaration": true,
    "strict": true,
    "esModuleInterop": true,
    "skipLibCheck": true,
    "outDir": "./dist",
    "rootDir": "."
  },
  "include": ["index.ts", "runtime.ts", "apis/**/*.ts", "models/**/*.ts"]
}
EOF

echo "Generated TypeScript Fetch SDK at ${OUTPUT_DIR}"
