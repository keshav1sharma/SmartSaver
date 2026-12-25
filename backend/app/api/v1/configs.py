import hashlib
from collections.abc import Sequence
from typing import Annotated

from fastapi import APIRouter, Depends, Header, HTTPException, Response, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import Settings, get_settings
from app.db.models import ProviderConfig
from app.db.session import get_db_session
from app.schemas.configs import ConfigsListResponse, ProviderConfigPayload

router = APIRouter(prefix="/configs", tags=["configs"])


def compute_etag(pairs: Sequence[tuple[str, int]]) -> str:
    canonical = ",".join(f"{pid}:{seq}" for pid, seq in sorted(pairs))
    digest = hashlib.sha256(canonical.encode("utf-8")).hexdigest()[:16]
    return f'W/"{digest}"'


def _strip_weak_prefix(etag: str) -> str:
    cleaned = etag.strip()
    if cleaned.startswith("W/"):
        return cleaned[2:].strip()
    return cleaned


def etag_matches(if_none_match: str | None, etag: str) -> bool:
    if not if_none_match:
        return False
    target = _strip_weak_prefix(etag)
    for candidate in if_none_match.split(","):
        cleaned = candidate.strip()
        if cleaned == "*" or _strip_weak_prefix(cleaned) == target:
            return True
    return False


def validate_config_schema(x_config_schema: str | None, supported_version: int) -> None:
    if x_config_schema is None:
        return
    try:
        requested = int(x_config_schema)
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_426_UPGRADE_REQUIRED,
            detail=f"Invalid X-Config-Schema header: {x_config_schema}",
        ) from exc
    if requested < 1 or requested > supported_version:
        raise HTTPException(
            status_code=status.HTTP_426_UPGRADE_REQUIRED,
            detail=(
                f"Unsupported X-Config-Schema: {requested}. "
                f"Supported version: {supported_version}"
            ),
        )


async def fetch_latest_configs(session: AsyncSession) -> list[ProviderConfig]:
    stmt = (
        select(ProviderConfig)
        .distinct(ProviderConfig.platform_id)
        .order_by(ProviderConfig.platform_id, ProviderConfig.publish_seq.desc())
    )
    result = await session.execute(stmt)
    return list(result.scalars().all())


async def fetch_latest_config(
    session: AsyncSession, platform_id: str
) -> ProviderConfig | None:
    stmt = (
        select(ProviderConfig)
        .where(ProviderConfig.platform_id == platform_id)
        .order_by(ProviderConfig.publish_seq.desc())
        .limit(1)
    )
    result = await session.execute(stmt)
    return result.scalar_one_or_none()


@router.get(
    "",
    response_model=ConfigsListResponse,
    responses={304: {"description": "Not Modified"}, 426: {"description": "Upgrade Required"}},
)
async def list_configs(
    response: Response,
    session: Annotated[AsyncSession, Depends(get_db_session)],
    settings: Annotated[Settings, Depends(get_settings)],
    if_none_match: Annotated[str | None, Header()] = None,
    x_config_schema: Annotated[str | None, Header()] = None,
) -> ConfigsListResponse | Response:
    validate_config_schema(x_config_schema, settings.supported_config_schema_version)

    rows = await fetch_latest_configs(session)
    etag = compute_etag([(row.platform_id, row.publish_seq) for row in rows])
    headers = {"ETag": etag, "Cache-Control": "public, max-age=60"}

    if etag_matches(if_none_match, etag):
        return Response(status_code=status.HTTP_304_NOT_MODIFIED, headers=headers)

    for key, value in headers.items():
        response.headers[key] = value

    return ConfigsListResponse(
        configs=[ProviderConfigPayload.model_validate(row.config_json) for row in rows],
        poll_interval_sec=settings.config_poll_interval_sec,
    )


@router.get(
    "/{platform_id}",
    response_model=ProviderConfigPayload,
    responses={
        304: {"description": "Not Modified"},
        404: {"description": "Platform config not found"},
        426: {"description": "Upgrade Required"},
    },
)
async def get_config(
    platform_id: str,
    response: Response,
    session: Annotated[AsyncSession, Depends(get_db_session)],
    settings: Annotated[Settings, Depends(get_settings)],
    if_none_match: Annotated[str | None, Header()] = None,
    x_config_schema: Annotated[str | None, Header()] = None,
) -> ProviderConfigPayload | Response:
    validate_config_schema(x_config_schema, settings.supported_config_schema_version)

    row = await fetch_latest_config(session, platform_id)
    if row is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"Config not found for platform: {platform_id}",
        )

    etag = compute_etag([(row.platform_id, row.publish_seq)])
    headers = {"ETag": etag, "Cache-Control": "public, max-age=60"}

    if etag_matches(if_none_match, etag):
        return Response(status_code=status.HTTP_304_NOT_MODIFIED, headers=headers)

    for key, value in headers.items():
        response.headers[key] = value

    return ProviderConfigPayload.model_validate(row.config_json)
