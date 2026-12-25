from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Annotated

from fastapi import Depends, FastAPI, HTTPException, status
from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.v1.router import v1_router
from app.config import get_settings
from app.db.session import dispose_engine, get_db_session, get_session_factory
from app.matching.providers import get_daily_spend_guard
from app.schemas.configs import HealthResponse
from app.security.rate_limit import get_rate_limiter


@asynccontextmanager
async def lifespan(_app: FastAPI) -> AsyncIterator[None]:
    settings = get_settings()
    get_rate_limiter().configure(settings.match_rate_limit_per_min)
    get_daily_spend_guard().configure(settings.match_daily_usd_cap)
    get_session_factory()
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
