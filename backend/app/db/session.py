from collections.abc import AsyncIterator
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

from sqlalchemy.ext.asyncio import (
    AsyncEngine,
    AsyncSession,
    async_sessionmaker,
    create_async_engine,
)
from sqlalchemy.orm import DeclarativeBase

from app.config import get_settings


class Base(DeclarativeBase):
    pass


_engine: AsyncEngine | None = None
_session_factory: async_sessionmaker[AsyncSession] | None = None


def normalize_async_database_url(database_url: str) -> str:
    """Normalize Postgres URLs (e.g. Neon/Cloud SQL) for SQLAlchemy + asyncpg."""
    url = database_url.strip()
    if url.startswith("postgres://"):
        url = "postgresql+asyncpg://" + url[len("postgres://") :]
    elif url.startswith("postgresql://"):
        url = "postgresql+asyncpg://" + url[len("postgresql://") :]

    if not url.startswith("postgresql+asyncpg://"):
        return url

    parts = urlsplit(url)
    if not parts.query:
        return url

    raw_params = parse_qsl(parts.query, keep_blank_values=True)
    normalized_params: list[tuple[str, str]] = []
    has_ssl = any(k.lower() == "ssl" for k, _ in raw_params)

    for key, value in raw_params:
        lower_key = key.lower()
        if lower_key == "channel_binding":
            continue
        if lower_key == "sslmode":
            if not has_ssl:
                ssl_val = value.lower()
                if ssl_val == "disable":
                    normalized_params.append(("ssl", "disable"))
                else:
                    normalized_params.append(("ssl", "require"))
                has_ssl = True
            continue
        normalized_params.append((key, value))

    return urlunsplit(parts._replace(query=urlencode(normalized_params)))


def create_engine_and_sessionmaker(
    database_url: str | None = None,
) -> tuple[AsyncEngine, async_sessionmaker[AsyncSession]]:
    url = normalize_async_database_url(database_url or get_settings().database_url)
    engine = create_async_engine(url, pool_pre_ping=True)
    session_factory = async_sessionmaker(engine, expire_on_commit=False)
    return engine, session_factory


def get_session_factory() -> async_sessionmaker[AsyncSession]:
    global _engine, _session_factory
    if _session_factory is None:
        _engine, _session_factory = create_engine_and_sessionmaker()
    return _session_factory


async def dispose_engine() -> None:
    global _engine, _session_factory
    if _engine is not None:
        await _engine.dispose()
        _engine = None
        _session_factory = None


async def get_db_session() -> AsyncIterator[AsyncSession]:
    session_factory = get_session_factory()
    async with session_factory() as session:
        yield session
