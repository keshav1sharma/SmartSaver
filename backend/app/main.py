import asyncio
import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Annotated

from fastapi import Depends, FastAPI, HTTPException, status
from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.v1.router import v1_router
from app.config import get_settings
from app.db.session import dispose_engine, get_db_session, get_session_factory
from app.matching.providers import get_daily_spend_guard, warmup_local_ce_runtime
from app.schemas.configs import HealthResponse
from app.security.rate_limit import get_rate_limiter

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(_app: FastAPI) -> AsyncIterator[None]:
    settings = get_settings()
    get_rate_limiter().configure(settings.match_rate_limit_per_min)
    get_daily_spend_guard().configure(settings.match_daily_usd_cap)
    get_session_factory()
    if settings.match_judge_provider.lower() == "local_ce" and settings.local_ce_warmup_on_startup:
        try:
            await asyncio.to_thread(
                warmup_local_ce_runtime,
                model_id=settings.match_judge_model or settings.local_ce_model,
                onnx_file=settings.local_ce_onnx_file,
                tokenizer_file=settings.local_ce_tokenizer_file,
                max_length=settings.local_ce_max_length,
                num_threads=settings.local_ce_num_threads,
                cache_dir=settings.local_ce_cache_dir,
            )
            logger.info("Local ONNX cross-encoder warmed up at startup.")
        except Exception as exc:
            logger.warning("Local ONNX cross-encoder startup warm-up skipped: %s", exc)
    try:
        yield
    finally:
        await dispose_engine()


app = FastAPI(
    title="SmartSaver Backend",
    version="0.1.0",
    description="Control plane and SKU identity backend for SmartSaver.",
    lifespan=lifespan,
)

app.include_router(v1_router, prefix="/v1")


@app.get("/healthz", response_model=HealthResponse, tags=["health"])
@app.get("/health", response_model=HealthResponse, tags=["health"], include_in_schema=False)
async def healthz(
    session: Annotated[AsyncSession, Depends(get_db_session)],
) -> HealthResponse:
    try:
        await session.execute(text("SELECT 1"))
    except Exception as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Database unavailable",
        ) from exc
    return HealthResponse(status="ok", db="ok")
