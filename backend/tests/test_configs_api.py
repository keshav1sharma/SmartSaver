import json
import uuid
from pathlib import Path
from typing import Any

import pytest
from httpx import AsyncClient
from sqlalchemy import select, text
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models import (
    AntiMergePair,
    CanonicalProduct,
    CanonicalSKU,
    FeedbackStatus,
    MatchFeedbackQueue,
    MatchSource,
    Platform,
    PlatformSKUMapping,
    ProviderConfig,
    UnitType,
)
from app.db.seed_configs import seed_configs_from_dir, upsert_provider_config

PLATFORMS = [
    "blinkit",
    "zepto",
    "instamart",
    "bbnow",
    "flipkart_minutes",
    "amazon_now",
    "jiomart",
]


def _make_provider_payload(
    platform_id: str,
    publish_seq: int = 1,
    enabled: bool = True,
) -> dict[str, Any]:
    return {
        "schema_version": 1,
        "platform_id": platform_id,
        "publish_seq": publish_seq,
        "min_client_version": "1.0.0",
        "enabled": enabled,
        "allowed_origins": [f"https://{platform_id}.example.com"],
        "capabilities": {
            "guest_search": True,
            "warm_mode": "none",
            "address_sync_mode": "cookie",
            "cart_transfer_mode": "local_storage_preload",
            "app_handoff_support": "unsupported",
            "supports_read_only_cart_poll": False,
            "supports_order_history": True,
            "supports_coupons": False,
            "supports_direct_cod": False,
        },
        "fee_slabs": {
            "min_order_paise": 9900,
            "free_delivery_threshold_paise": 19900,
            "base_delivery_fee_paise": 2500,
            "small_cart_threshold_paise": 9900,
            "small_cart_fee_paise": 2000,
            "handling_fee_paise": 990,
        },
        "knobs": {
            "searchPageCount": {"value": 5, "type": "int", "min": 1, "max": 10},
        },
        "rate_limits": {
            "max_concurrent_requests": 2,
            "search_cooldown_ms": 60000,
            "challenge_cooldown_ms": 600000,
        },
        "auth_signals": {
            "expired_http_statuses": [401],
            "expired_body_substrings": ["LOGIN_REQUIRED"],
            "detect_html_on_json": True,
            "challenged_http_statuses": [403, 429],
            "upgrade_required_statuses": [426],
        },
        "failover": {
            "trigger_statuses": [406],
            "trigger_body_substrings": [],
            "retry_origins": [],
        },
        "webview_rules": {
            "block_subresource_types": ["image", "font"],
            "block_url_patterns": [],
            "allow_navigation_schemes": ["https", "upi"],
            "block_navigation_schemes": ["intent"],
        },
        "deep_links": {
            "android_packages": [f"com.{platform_id}.app"],
            "ios_url_schemes": [f"{platform_id}://"],
            "checkout_candidates": [f"https://{platform_id}.example.com/cart"],
            "app_home_url": f"https://{platform_id}.example.com/",
            "fallback_web_url": f"https://{platform_id}.example.com/cart",
        },
    }


def _write_seed_dir(tmp_path: Path, publish_seq: int = 1) -> Path:
    seed_dir = tmp_path / "providers"
    seed_dir.mkdir(parents=True, exist_ok=True)
    for idx, pid in enumerate(PLATFORMS):
        payload = _make_provider_payload(
            pid,
            publish_seq=publish_seq,
            enabled=idx < 4,
        )
        (seed_dir / f"{pid}.json").write_text(json.dumps(payload), encoding="utf-8")
    return seed_dir


@pytest.mark.asyncio
async def test_healthz_returns_ok(client: AsyncClient) -> None:
    resp = await client.get("/healthz")
    assert resp.status_code == 200
    assert resp.json() == {"status": "ok", "db": "ok"}


@pytest.mark.asyncio
async def test_seed_configs_handles_missing_and_empty_dir(
    db_session: AsyncSession, tmp_path: Path
) -> None:
    missing_dir = tmp_path / "does_not_exist"
    counts = await seed_configs_from_dir(db_session, missing_dir)
    assert counts == {"inserted": 0, "skipped_existing": 0, "rejected_rollback": 0}

    empty_dir = tmp_path / "empty"
    empty_dir.mkdir()
    counts = await seed_configs_from_dir(db_session, empty_dir)
    assert counts == {"inserted": 0, "skipped_existing": 0, "rejected_rollback": 0}


@pytest.mark.asyncio
async def test_seed_configs_idempotent_and_monotonic_publish_seq(
    db_session: AsyncSession, tmp_path: Path
) -> None:
    seed_dir = _write_seed_dir(tmp_path, publish_seq=5)
    first = await seed_configs_from_dir(db_session, seed_dir)
    assert first == {"inserted": 7, "skipped_existing": 0, "rejected_rollback": 0}

    # Re-running with same publish_seq is idempotent
    second = await seed_configs_from_dir(db_session, seed_dir)
    assert second == {"inserted": 0, "skipped_existing": 7, "rejected_rollback": 0}

    # Attempting to seed an older publish_seq is rejected without overwriting
    rollback_outcome = await upsert_provider_config(
        db_session, _make_provider_payload("zepto", publish_seq=3)
    )
    assert rollback_outcome == "rejected_rollback"

    # Seeding a newer publish_seq succeeds
    upgrade_outcome = await upsert_provider_config(
        db_session, _make_provider_payload("zepto", publish_seq=6)
    )
    assert upgrade_outcome == "inserted"
    await db_session.commit()

    rows = (
        await db_session.execute(
            select(ProviderConfig)
            .where(ProviderConfig.platform_id == "zepto")
            .order_by(ProviderConfig.publish_seq.desc())
        )
    ).scalars().all()
    assert [r.publish_seq for r in rows] == [6, 5]


@pytest.mark.asyncio
async def test_configs_list_and_etag_304(
    client: AsyncClient, db_session: AsyncSession, tmp_path: Path
) -> None:
    seed_dir = _write_seed_dir(tmp_path, publish_seq=10)
    await seed_configs_from_dir(db_session, seed_dir)

    resp = await client.get("/v1/configs")
    assert resp.status_code == 200
    etag = resp.headers.get("ETag")
    assert etag is not None and etag.startswith('W/"')

    body = resp.json()
    assert body["poll_interval_sec"] == 3600
    returned_ids = {cfg["platform_id"] for cfg in body["configs"]}
    assert returned_ids == set(PLATFORMS)

    # Matching If-None-Match returns 304
    not_modified = await client.get("/v1/configs", headers={"If-None-Match": etag})
    assert not_modified.status_code == 304
    assert not_modified.headers.get("ETag") == etag
    assert not_modified.content == b""

    # Stale If-None-Match returns 200
    stale = await client.get("/v1/configs", headers={"If-None-Match": 'W/"stale"'})
    assert stale.status_code == 200

    # Advancing publish_seq changes ETag
    await upsert_provider_config(
        db_session, _make_provider_payload("blinkit", publish_seq=11)
    )
    await db_session.commit()
    updated = await client.get("/v1/configs", headers={"If-None-Match": etag})
    assert updated.status_code == 200
    assert updated.headers.get("ETag") != etag


@pytest.mark.asyncio
async def test_single_config_etag_404_and_426(
    client: AsyncClient, db_session: AsyncSession, tmp_path: Path
) -> None:
    seed_dir = _write_seed_dir(tmp_path, publish_seq=4)
    await seed_configs_from_dir(db_session, seed_dir)

    resp = await client.get("/v1/configs/zepto", headers={"X-Config-Schema": "1"})
    assert resp.status_code == 200
    assert resp.json()["platform_id"] == "zepto"
    assert resp.json()["publish_seq"] == 4
    etag = resp.headers["ETag"]
    assert etag.startswith('W/"')

    resp_304 = await client.get("/v1/configs/zepto", headers={"If-None-Match": etag})
    assert resp_304.status_code == 304

    resp_404 = await client.get("/v1/configs/unknown_store")
    assert resp_404.status_code == 404

    resp_426_list = await client.get("/v1/configs", headers={"X-Config-Schema": "99"})
    assert resp_426_list.status_code == 426

    resp_426_single = await client.get(
        "/v1/configs/zepto", headers={"X-Config-Schema": "2"}
    )
    assert resp_426_single.status_code == 426


@pytest.mark.asyncio
async def test_postgres_schema_indexes_and_pg_trgm(db_session: AsyncSession) -> None:
    ext = await db_session.scalar(
        text("SELECT extname FROM pg_extension WHERE extname = 'pg_trgm'")
    )
    assert ext == "pg_trgm"

    tables = set(
        (
            await db_session.execute(
                text(
                    "SELECT tablename FROM pg_tables "
                    "WHERE schemaname = 'public'"
                )
            )
        ).scalars().all()
    )
    expected_tables = {
        "platforms",
        "provider_configs",
        "canonical_products",
        "canonical_skus",
        "platform_sku_mappings",
        "anti_merge_pairs",
        "match_feedback_queue",
    }
    assert expected_tables.issubset(tables)

    indexes = set(
        (
            await db_session.execute(
                text(
                    "SELECT indexname FROM pg_indexes "
                    "WHERE tablename = 'canonical_skus'"
                )
            )
        ).scalars().all()
    )
    assert "ix_canonical_skus_blocking" in indexes
    assert "ix_canonical_skus_display_title_trgm" in indexes

    # Verify M1 identity graph relations and pg_trgm similarity query
    db_session.add(Platform(id="blinkit", display_name="Blinkit"))
    db_session.add(Platform(id="zepto", display_name="Zepto"))
    product = CanonicalProduct(
        id=uuid.uuid4(),
        brand="Amul",
        normalized_name="taaza toned milk",
        category="dairy",
        attributes_json={},
    )
    db_session.add(product)
    await db_session.flush()

    sku = CanonicalSKU(
        id=uuid.uuid4(),
        canonical_product_id=product.id,
        display_title="Amul Taaza Toned Milk 1 L",
        brand="Amul",
        unit_type=UnitType.ml,
        qty_min_value=1000,
        qty_max_value=1000,
        pack_count=1,
        total_normalized_qty=1000,
    )
    db_session.add(sku)
    await db_session.flush()

    db_session.add(
        PlatformSKUMapping(
            platform_id="blinkit",
            catalog_id="19512",
            canonical_sku_id=sku.id,
            raw_title="Amul Taaza Toned Fresh Milk",
            raw_pack_text="1 L",
            match_source=MatchSource.deterministic,
            confidence_score=0.98,
        )
    )
    db_session.add(
        AntiMergePair(
            platform_a="blinkit",
            catalog_id_a="19512",
            platform_b="zepto",
            catalog_id_b="99999",
            reason="Different fat variant (Gold vs Taaza)",
        )
    )
    db_session.add(
        MatchFeedbackQueue(
            source_canonical_sku_id=sku.id,
            platform_id="zepto",
            rejected_catalog_id="99999",
            attested_device_hashes=["hash1"],
            attested_report_count=1,
            status=FeedbackStatus.pending,
        )
    )
    await db_session.commit()

    sim = await db_session.scalar(
        text(
            "SELECT similarity(display_title, 'Amul Taaza Milk') "
            "FROM canonical_skus LIMIT 1"
        )
    )
    assert sim is not None and sim > 0.3
