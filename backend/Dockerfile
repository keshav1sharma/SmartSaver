# syntax=docker/dockerfile:1.7
# Build from the repository root so contracts/configs/providers/ is available:
#   docker build -f backend/Dockerfile -t smartsaver-api .

FROM python:3.12-slim

ARG LOCAL_CE_HF_REPO=keshav8k/smartsaver-sku-matcher-v2
ARG LOCAL_CE_MODEL_SUBDIR=gte_modernbert_149m_v2
ARG BAKE_LOCAL_CE_MODEL=true

COPY --from=ghcr.io/astral-sh/uv:0.6 /uv /usr/local/bin/uv

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    UV_COMPILE_BYTECODE=1 \
    UV_LINK_MODE=copy

WORKDIR /app

# Install CPU-only backend + local-ml (onnxruntime, tokenizers, numpy, huggingface-hub; zero PyTorch)
COPY backend/pyproject.toml backend/uv.lock ./backend/
RUN cd backend && uv sync --frozen --no-dev --extra local-ml

# Pre-bake the INT8 ONNX model + tokenizer into the image so cold starts never hit HuggingFace
RUN if [ "${BAKE_LOCAL_CE_MODEL}" = "true" ]; then \
      cd backend && uv run --no-sync python -c "\
import pathlib, shutil; \
from huggingface_hub import hf_hub_download; \
repo = '${LOCAL_CE_HF_REPO}'; \
subdir = '${LOCAL_CE_MODEL_SUBDIR}'; \
dst = pathlib.Path('/app/models') / subdir; \
dst.mkdir(parents=True, exist_ok=True); \
shutil.copy(hf_hub_download(repo, f'{subdir}/model_int8.onnx'), dst / 'model_int8.onnx'); \
shutil.copy(hf_hub_download(repo, f'{subdir}/tokenizer.json'), dst / 'tokenizer.json'); \
print(f'Baked ONNX model into {dst}')" && \
      rm -rf /root/.cache/huggingface; \
    fi

# Copy application code and provider config contracts
COPY backend ./backend
COPY contracts/configs/providers ./contracts/configs/providers

WORKDIR /app/backend

ENV PROVIDERS_CONFIG_DIR=/app/contracts/configs/providers \
    LOCAL_CE_MODEL=/app/models/${LOCAL_CE_MODEL_SUBDIR} \
    LOCAL_CE_ONNX_FILE=model_int8.onnx \
    LOCAL_CE_TOKENIZER_FILE=tokenizer.json \
    LOCAL_CE_NUM_THREADS=2 \
    LOCAL_CE_WARMUP_ON_STARTUP=true \
    PORT=8000

EXPOSE 8000

CMD ["sh", "-c", "exec uv run --no-sync uvicorn app.main:app --host 0.0.0.0 --port ${PORT} --workers 1"]
