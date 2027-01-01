from unittest.mock import AsyncMock, MagicMock

import pytest
from httpx import AsyncClient
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.v1 import match as match_api
from app.config import Settings
from app.db.models import Platform, PlatformSKUMapping
from app.db.session import normalize_async_database_url
from app.main import app, lifespan
from app.matching.providers import LocalCrossEncoderJudgeProvider
from app.security.rate_limit import get_rate_limiter


def test_normalize_async_database_url_handles_neon_and_postgres_schemes() -> None:
    neon_url = (
        "postgresql://user:pass@ep-cool-123.ap-south-1.aws.neon.tech/neondb"
        "?sslmode=require&channel_binding=require"
    )
    assert normalize_async_database_url(neon_url) == (
        "postgresql+asyncpg://user:pass@ep-cool-123.ap-south-1.aws.neon.tech/neondb?ssl=require"
    )

    legacy = "postgres://u:p@localhost:5432/smartsaver"
    assert normalize_async_database_url(legacy) == "postgresql+asyncpg://u:p@localhost:5432/smartsaver"

    already_async = "postgresql+asyncpg://u:p@localhost:5432/smartsaver?ssl=require"
    assert normalize_async_database_url(already_async) == already_async

    disabled_ssl = "postgresql://u:p@localhost:5432/smartsaver?sslmode=disable"
    assert (
        normalize_async_database_url(disabled_ssl)
        == "postgresql+asyncpg://u:p@localhost:5432/smartsaver?ssl=disable"
    )


@pytest.mark.asyncio
async def test_inline_pre_verified_matches_persist_without_background_task(
    client: AsyncClient,
    db_session: AsyncSession,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    get_rate_limiter().reset()
    for pid, name in (("blinkit", "Blinkit"), ("instamart", "Instamart")):
        db_session.add(Platform(id=pid, display_name=name))
    await db_session.commit()

    # Fail if background_enrich_cold_pairs is invoked — inline persistence must handle pre_verified.
    bg_mock = AsyncMock(
        side_effect=AssertionError("background task should not run for pre_verified")
    )
    monkeypatch.setattr(match_api, "background_enrich_cold_pairs", bg_mock)

    inline_judge = LocalCrossEncoderJudgeProvider(
        threshold=0.75,
        inline_enabled=True,
        batch_scorer=lambda pairs: [0.95 for _ in pairs],
    )
    app.dependency_overrides[match_api.get_match_judge_provider] = lambda: inline_judge
    try:
        resp = await client.post(
            "/v1/match/cluster",
            json={
                "query": "pears",
                "results_by_platform": {
                    "blinkit": [
                        {
                            "catalog_id": "blk-inline-1",
                            "raw_title": "Pears Pure And Gentle Body Wash",
                            "raw_pack_text": "750 ml",
                            "brand": "Pears",
                        }
                    ],
                    "instamart": [
                        {
                            "catalog_id": "ins-inline-1",
                            "raw_title": "Pears Pure & Gentle Shower Gel XL",
                            "raw_pack_text": "750 ml",
                            "brand": "Pears",
                        }
                    ],
                },
            },
        )
    finally:
        app.dependency_overrides.pop(match_api.get_match_judge_provider, None)

    assert resp.status_code == 200
    assert bg_mock.await_count == 0

    rows = (await db_session.execute(select(PlatformSKUMapping))).scalars().all()
    mapped_keys = {(r.platform_id, r.catalog_id) for r in rows}
    assert ("blinkit", "blk-inline-1") in mapped_keys
    assert ("instamart", "ins-inline-1") in mapped_keys


@pytest.mark.asyncio
async def test_lifespan_warms_local_ce_and_tolerates_warmup_errors(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app import main as main_module

    fake_settings = Settings(
        match_judge_provider="local_ce",
        local_ce_model="/app/models/gte_modernbert_149m_v2",
        local_ce_num_threads=2,
        local_ce_warmup_on_startup=True,
    )
    warmup_mock = MagicMock()
    monkeypatch.setattr(main_module, "get_settings", lambda: fake_settings)
    monkeypatch.setattr(main_module, "warmup_local_ce_runtime", warmup_mock)
    monkeypatch.setattr(main_module, "get_session_factory", lambda: MagicMock())
    monkeypatch.setattr(main_module, "dispose_engine", AsyncMock())

    async with lifespan(app):
        pass

    warmup_mock.assert_called_once_with(
        model_id="/app/models/gte_modernbert_149m_v2",
        onnx_file=fake_settings.local_ce_onnx_file,
        tokenizer_file=fake_settings.local_ce_tokenizer_file,
        max_length=fake_settings.local_ce_max_length,
        num_threads=2,
        cache_dir=None,
    )

    # Ensure startup does not crash if warm-up fails (e.g., optional ML deps missing).
    failing_warmup = MagicMock(side_effect=RuntimeError("missing onnxruntime"))
    monkeypatch.setattr(main_module, "warmup_local_ce_runtime", failing_warmup)

    async with lifespan(app):
        pass

    failing_warmup.assert_called_once()


@pytest.mark.asyncio
async def test_health_alias_returns_ok_for_cloud_run_gfe(client: AsyncClient) -> None:
    resp = await client.get("/health")
    assert resp.status_code == 200
    assert resp.json() == {"status": "ok", "db": "ok"}
