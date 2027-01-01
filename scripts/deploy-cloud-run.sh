#!/usr/bin/env bash
set -euo pipefail

# Deploy SmartSaver FastAPI + baked ONNX SKU matcher to Google Cloud Run (Mumbai Tier 1).
#
# Required env vars:
#   GCP_PROJECT_ID   - Google Cloud project ID
#   DATABASE_URL     - Neon/Postgres connection string (postgresql:// or postgresql+asyncpg://)
#
# Optional env vars:
#   GCP_REGION            (default: asia-south1)
#   CLOUD_RUN_SERVICE     (default: smartsaver-api)
#   ARTIFACT_REPO         (default: smartsaver)
#   LOCAL_CE_MODEL_SUBDIR (default: gte_modernbert_149m_v2; standby: deberta_v3_xsmall_71m_v2)
#   OLA_MAPS_API_KEY      (optional; enables /v1/places/*)
#   MIN_INSTANCES         (default: 0)
#   MAX_INSTANCES         (default: 3)
#   CPU_COUNT             (default: 2)
#   MEMORY_LIMIT          (default: 2Gi)
#   CONCURRENCY           (default: 6)
#   SKIP_DB_MIGRATE       (default: false)

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

GCP_PROJECT_ID="${GCP_PROJECT_ID:-$(gcloud config get-value project 2>/dev/null || true)}"
GCP_REGION="${GCP_REGION:-asia-south1}"
CLOUD_RUN_SERVICE="${CLOUD_RUN_SERVICE:-smartsaver-api}"
ARTIFACT_REPO="${ARTIFACT_REPO:-smartsaver}"
LOCAL_CE_MODEL_SUBDIR="${LOCAL_CE_MODEL_SUBDIR:-gte_modernbert_149m_v2}"
MIN_INSTANCES="${MIN_INSTANCES:-0}"
MAX_INSTANCES="${MAX_INSTANCES:-3}"
CPU_COUNT="${CPU_COUNT:-2}"
MEMORY_LIMIT="${MEMORY_LIMIT:-2Gi}"
CONCURRENCY="${CONCURRENCY:-6}"
SKIP_DB_MIGRATE="${SKIP_DB_MIGRATE:-false}"

if ! command -v gcloud >/dev/null 2>&1; then
  echo "Error: gcloud CLI is not installed. Install it via: brew install --cask google-cloud-sdk" >&2
  exit 1
fi

if [[ -z "${GCP_PROJECT_ID}" || "${GCP_PROJECT_ID}" == "(unset)" ]]; then
  echo "Error: GCP_PROJECT_ID is required (or run: gcloud config set project <PROJECT_ID>)" >&2
  exit 1
fi

if [[ -z "${DATABASE_URL:-}" ]]; then
  echo "Error: DATABASE_URL is required (e.g. your Neon Mumbai Postgres connection string)." >&2
  exit 1
fi

IMAGE_TAG="$(git -C "${REPO_ROOT}" rev-parse --short HEAD 2>/dev/null || date +%Y%m%d%H%M%S)"
IMAGE_URI="${GCP_REGION}-docker.pkg.dev/${GCP_PROJECT_ID}/${ARTIFACT_REPO}/${CLOUD_RUN_SERVICE}:${IMAGE_TAG}"

echo "==> Project:  ${GCP_PROJECT_ID}"
echo "==> Region:   ${GCP_REGION}"
echo "==> Service:  ${CLOUD_RUN_SERVICE}"
echo "==> Model:    ${LOCAL_CE_MODEL_SUBDIR} (baked into image)"
echo "==> Image:    ${IMAGE_URI}"

echo "==> 1/5 Enabling required Google Cloud APIs..."
gcloud services enable \
  run.googleapis.com \
  cloudbuild.googleapis.com \
  artifactregistry.googleapis.com \
  --project "${GCP_PROJECT_ID}"

echo "==> 2/5 Ensuring Artifact Registry repository exists..."
if ! gcloud artifacts repositories describe "${ARTIFACT_REPO}" \
  --location "${GCP_REGION}" \
  --project "${GCP_PROJECT_ID}" >/dev/null 2>&1; then
  gcloud artifacts repositories create "${ARTIFACT_REPO}" \
    --repository-format=docker \
    --location="${GCP_REGION}" \
    --description="SmartSaver container images" \
    --project="${GCP_PROJECT_ID}"
fi

echo "==> 3/5 Building & pushing container image via Cloud Build..."
gcloud builds submit "${REPO_ROOT}" \
  --project "${GCP_PROJECT_ID}" \
  --config "${REPO_ROOT}/infra/cloudbuild.yaml" \
  --substitutions "_IMAGE_URI=${IMAGE_URI},_LOCAL_CE_MODEL_SUBDIR=${LOCAL_CE_MODEL_SUBDIR}"

if [[ "${SKIP_DB_MIGRATE}" != "true" ]]; then
  echo "==> 4/5 Running Alembic migrations & seeding provider configs against DATABASE_URL..."
  (
    cd "${REPO_ROOT}/backend"
    DATABASE_URL="${DATABASE_URL}" uv run alembic upgrade head
    DATABASE_URL="${DATABASE_URL}" uv run python -m app.db.seed_configs
  )
else
  echo "==> 4/5 Skipping DB migrations (SKIP_DB_MIGRATE=true)"
fi

echo "==> 5/5 Deploying to Cloud Run..."
ENV_FILE="$(mktemp)"
trap 'rm -f "${ENV_FILE}"' EXIT

cat > "${ENV_FILE}" <<EOF
DATABASE_URL: "${DATABASE_URL}"
APP_ENV: "prod"
ALLOW_DEV_ATTESTATION_BYPASS: "true"
MATCH_JUDGE_PROVIDER: "local_ce"
LOCAL_CE_MODEL: "/app/models/${LOCAL_CE_MODEL_SUBDIR}"
LOCAL_CE_ONNX_FILE: "model_int8.onnx"
LOCAL_CE_TOKENIZER_FILE: "tokenizer.json"
LOCAL_CE_THRESHOLD: "0.75"
LOCAL_CE_MAX_LENGTH: "128"
LOCAL_CE_NUM_THREADS: "${CPU_COUNT}"
LOCAL_CE_SYMMETRIC: "false"
LOCAL_CE_INLINE_ENABLED: "true"
LOCAL_CE_INLINE_MAX_PAIRS: "30"
LOCAL_CE_BATCH_SIZE: "16"
LOCAL_CE_WARMUP_ON_STARTUP: "true"
EOF

if [[ -n "${OLA_MAPS_API_KEY:-}" ]]; then
  printf 'OLA_MAPS_API_KEY: "%s"\n' "${OLA_MAPS_API_KEY}" >> "${ENV_FILE}"
fi

gcloud run deploy "${CLOUD_RUN_SERVICE}" \
  --project "${GCP_PROJECT_ID}" \
  --region "${GCP_REGION}" \
  --image "${IMAGE_URI}" \
  --platform managed \
  --allow-unauthenticated \
  --cpu "${CPU_COUNT}" \
  --memory "${MEMORY_LIMIT}" \
  --cpu-boost \
  --min-instances "${MIN_INSTANCES}" \
  --max-instances "${MAX_INSTANCES}" \
  --concurrency "${CONCURRENCY}" \
  --timeout 60 \
  --env-vars-file "${ENV_FILE}"

SERVICE_URL="$(gcloud run services describe "${CLOUD_RUN_SERVICE}" \
  --project "${GCP_PROJECT_ID}" \
  --region "${GCP_REGION}" \
  --format='value(status.url)')"

echo ""
echo "==> Deployed successfully: ${SERVICE_URL}"
echo "==> Verifying /health..."
curl -fsS "${SERVICE_URL}/health"
echo ""
echo "==> Done! Point your app or Cloudflare CNAME to: ${SERVICE_URL}"
