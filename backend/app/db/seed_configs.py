import asyncio
import json
from pathlib import Path
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import get_settings
from app.db.models import Platform, ProviderConfig
from app.db.session import create_engine_and_sessionmaker

PLATFORM_DISPLAY_NAMES: dict[str, str] = {
    "blinkit": "Blinkit",
    "zepto": "Zepto",
    "instamart": "Swiggy Instamart",
    "bbnow": "BigBasket Now",
    "flipkart_minutes": "Flipkart Minutes",
    "amazon_now": "Amazon Now",
    "jiomart": "JioMart",
}


async def upsert_provider_config(session: AsyncSession, payload: dict[str, Any]) -> str:
    platform_id = str(payload["platform_id"])
    schema_version = int(payload["schema_version"])
    publish_seq = int(payload["publish_seq"])
    min_client_version = str(payload["min_client_version"])
    enabled = bool(payload["enabled"])

    deep_links = payload.get("deep_links") or {}
    allowed_origins = list(payload.get("allowed_origins") or [])
    android_packages = list(deep_links.get("android_packages") or [])
    ios_url_schemes = list(deep_links.get("ios_url_schemes") or [])
    display_name = PLATFORM_DISPLAY_NAMES.get(
        platform_id, platform_id.replace("_", " ").title()
    )

    platform_stmt = (
        pg_insert(Platform)
        .values(
            id=platform_id,
            display_name=display_name,
            compiled_allowed_origins=allowed_origins,
            android_packages=android_packages,
            ios_url_schemes=ios_url_schemes,
            is_active=True,
        )
        .on_conflict_do_update(
            index_elements=[Platform.id],
            set_={
                "display_name": display_name,
                "compiled_allowed_origins": allowed_origins,
                "android_packages": android_packages,
                "ios_url_schemes": ios_url_schemes,
            },
        )
    )
    await session.execute(platform_stmt)

    max_seq_result = await session.execute(
        select(func.max(ProviderConfig.publish_seq)).where(
            ProviderConfig.platform_id == platform_id
        )
    )
    existing_max_seq = max_seq_result.scalar_one_or_none()

    if existing_max_seq is not None:
        if publish_seq < existing_max_seq:
            return "rejected_rollback"
        if publish_seq == existing_max_seq:
            return "skipped_existing"

    session.add(
        ProviderConfig(
            platform_id=platform_id,
            schema_version=schema_version,
            publish_seq=publish_seq,
            min_client_version=min_client_version,
            enabled=enabled,
            config_json=payload,
        )
    )
    await session.flush()
    return "inserted"


async def seed_configs_from_dir(
    session: AsyncSession, config_dir: Path | None = None
) -> dict[str, int]:
    target_dir = config_dir if config_dir is not None else get_settings().providers_config_dir
    counts = {"inserted": 0, "skipped_existing": 0, "rejected_rollback": 0}

    if not target_dir.exists() or not target_dir.is_dir():
        return counts

    for file_path in sorted(target_dir.glob("*.json")):
        payload = json.loads(file_path.read_text(encoding="utf-8"))
        outcome = await upsert_provider_config(session, payload)
        counts[outcome] += 1

    await session.commit()
    return counts


async def _main() -> None:
    engine, session_factory = create_engine_and_sessionmaker()
    try:
        async with session_factory() as session:
            counts = await seed_configs_from_dir(session)
            print(f"Seeded provider configs: {counts}")
    finally:
        await engine.dispose()


if __name__ == "__main__":
    asyncio.run(_main())
