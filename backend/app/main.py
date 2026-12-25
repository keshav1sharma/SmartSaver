from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Annotated

from fastapi import Depends, FastAPI, HTTPException, status
from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.v1.router import v1_router
from app.db.session import dispose_engine, get_db_session, get_session_factory
from app.schemas.configs import HealthResponse


@asynccontextmanager
async def lifespan(_app: FastAPI) -> AsyncIterator[None]:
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
