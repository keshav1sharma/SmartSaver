import uuid

import pytest
from httpx import AsyncClient
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.api.v1.match import get_match_judge_provider
from app.db.models import (
    AntiMergePair,
    CanonicalProduct,
    CanonicalSKU,
    FeedbackStatus,
    MatchFeedbackQueue,
    MatchSource,
    Platform,
    PlatformSKUMapping,
    UnitType,
)
from app.main import app
from app.matching.providers.base import JudgeCandidatePair, JudgeVerdict, MatchJudgeProvider
from app.security.rate_limit import get_rate_limiter


class _CountingFakeJudge(MatchJudgeProvider):
    provider_name = "fake"
    estimated_cost_per_call_usd = 0.0002

    def __init__(self, should_match: bool = True) -> None:
        self.calls: int = 0
        self.should_match = should_match

    async def judge_pair(self, pair: JudgeCandidatePair) -> JudgeVerdict:
        self.calls += 1
        return JudgeVerdict(
            is_match=self.should_match,
            confidence=0.95 if self.should_match else 0.1,
            reason="fake_judge",
            estimated_cost_usd=self.estimated_cost_per_call_usd,
        )


async def _seed_platforms(session: AsyncSession) -> None:
    for pid, name in (("blinkit", "Blinkit"), ("zepto", "Zepto"), ("instamart", "Instamart")):
        session.add(Platform(id=pid, display_name=name))
    await session.commit()


@pytest.mark.asyncio
async def test_cluster_rejects_over_20_items_per_store(client: AsyncClient) -> None:
    get_rate_limiter().reset()
    items = [
        {"catalog_id": f"b-{i}", "raw_title": f"Item {i}", "raw_pack_text": "100 g"}
        for i in range(21)
    ]
    resp = await client.post(
        "/v1/match/cluster",
        json={"query": "item", "results_by_platform": {"blinkit": items}},
    )
    assert resp.status_code == 422


@pytest.mark.asyncio
async def test_tier0_canonical_hit_zero_llm_calls(
    client: AsyncClient, db_session: AsyncSession
) -> None:
    get_rate_limiter().reset()
    await _seed_platforms(db_session)

    product = CanonicalProduct(brand="amul", normalized_name="taaza milk", category="dairy")
    db_session.add(product)
    await db_session.flush()

    sku = CanonicalSKU(
        canonical_product_id=product.id,
        display_title="Amul Taaza Toned Milk",
        brand="amul",
        unit_type=UnitType.ml,
        qty_min_value=500,
        qty_max_value=500,
        pack_count=1,
        total_normalized_qty=500,
    )
    db_session.add(sku)
    await db_session.flush()

    db_session.add_all(
        [
            PlatformSKUMapping(
                platform_id="blinkit",
                catalog_id="blk-500",
                canonical_sku_id=sku.id,
                raw_title="Amul Taaza Toned Milk 500 ml",
                raw_pack_text="500 ml",
                match_source=MatchSource.manual_verified,
                confidence_score=1.0,
            ),
            PlatformSKUMapping(
                platform_id="zepto",
                catalog_id="zep-500",
                canonical_sku_id=sku.id,
                raw_title="Amul Taaza Milk 500ml",
                raw_pack_text="500 ml",
                match_source=MatchSource.manual_verified,
                confidence_score=1.0,
            ),
        ]
    )
    await db_session.commit()

    fake_judge = _CountingFakeJudge()
    app.dependency_overrides[get_match_judge_provider] = lambda: fake_judge
    try:
        resp = await client.post(
            "/v1/match/cluster",
            json={
                "query": "amul taaza",
                "results_by_platform": {
                    "blinkit": [
                        {
                            "catalog_id": "blk-500",
                            "raw_title": "Amul Taaza Toned Milk 500 ml",
                            "raw_pack_text": "500 ml",
                        }
                    ],
                    "zepto": [
                        {
                            "catalog_id": "zep-500",
                            "raw_title": "Amul Taaza Milk 500ml",
                            "raw_pack_text": "500 ml",
                        }
                    ],
                },
            },
        )
    finally:
        app.dependency_overrides.pop(get_match_judge_provider, None)

    assert resp.status_code == 200
    data = resp.json()
    assert data["match_freshness"] == "canonical"
    assert len(data["clusters"]) == 1
    assert data["clusters"][0]["canonical_sku_id"] == str(sku.id)
    assert len(data["clusters"][0]["offers"]) == 2
    assert fake_judge.calls == 0


@pytest.mark.asyncio
async def test_cold_cluster_background_persists_then_hits_tier0(
    client: AsyncClient, db_session: AsyncSession
) -> None:
    get_rate_limiter().reset()
    await _seed_platforms(db_session)

    fake_judge = _CountingFakeJudge(should_match=True)
    app.dependency_overrides[get_match_judge_provider] = lambda: fake_judge
    payload = {
        "query": "tata salt",
        "results_by_platform": {
            "blinkit": [
                {
                    "catalog_id": "blk-salt-1",
                    "raw_title": "Tata Salt Vacuum Evaporated Iodised Salt",
                    "raw_pack_text": "1 kg",
                }
            ],
            "zepto": [
                {
                    "catalog_id": "zep-salt-1",
                    "raw_title": "Tata Salt Iodised Salt",
                    "raw_pack_text": "1000 g",
                }
            ],
        },
    }
    try:
        first_resp = await client.post("/v1/match/cluster", json=payload)
        assert first_resp.status_code == 200
        first_data = first_resp.json()
        assert first_data["match_freshness"] == "provisional"
        assert len(first_data["clusters"]) == 1
        assert fake_judge.calls == 1

        second_resp = await client.post("/v1/match/cluster", json=payload)
        assert second_resp.status_code == 200
        second_data = second_resp.json()
        assert second_data["match_freshness"] == "canonical"
        assert second_data["clusters"][0]["canonical_sku_id"] is not None
        assert fake_judge.calls == 1
    finally:
        app.dependency_overrides.pop(get_match_judge_provider, None)


@pytest.mark.asyncio
async def test_resolve_returns_known_and_needs_search(
    client: AsyncClient, db_session: AsyncSession
) -> None:
    get_rate_limiter().reset()
    await _seed_platforms(db_session)

    product = CanonicalProduct(brand="amul", normalized_name="butter", category="dairy")
    db_session.add(product)
    await db_session.flush()
    sku = CanonicalSKU(
        canonical_product_id=product.id,
        display_title="Amul Pasteurised Butter",
        brand="amul",
        unit_type=UnitType.g,
        qty_min_value=500,
        qty_max_value=500,
        pack_count=1,
        total_normalized_qty=500,
    )
    db_session.add(sku)
    await db_session.flush()
    db_session.add_all(
        [
            PlatformSKUMapping(
                platform_id="blinkit",
                catalog_id="blk-btr",
                canonical_sku_id=sku.id,
                raw_title="Amul Butter 500 g",
                raw_pack_text="500 g",
                match_source=MatchSource.deterministic,
                confidence_score=1.0,
            ),
            PlatformSKUMapping(
                platform_id="zepto",
                catalog_id="zep-btr",
                canonical_sku_id=sku.id,
                raw_title="Amul Butter 500g",
                raw_pack_text="500 g",
                match_source=MatchSource.deterministic,
                confidence_score=1.0,
            ),
        ]
    )
    await db_session.commit()

    resp = await client.post(
        "/v1/match/resolve",
        json={
            "target_platforms": ["zepto", "instamart"],
            "items": [
                {
                    "platform_id": "blinkit",
                    "catalog_id": "blk-btr",
                    "raw_title": "Amul Butter",
                    "raw_pack_text": "500 g",
                }
            ],
        },
    )
    assert resp.status_code == 200
    item = resp.json()["items"][0]
    assert item["canonical_sku_id"] == str(sku.id)
    assert item["resolved_catalog_ids"] == {"zepto": "zep-btr"}
    assert item["needs_search_platforms"] == ["instamart"]
    assert "amul" in item["normalized_search_query"]


@pytest.mark.asyncio
async def test_feedback_quorum_promotion_and_anti_merge_block(
    client: AsyncClient, db_session: AsyncSession
) -> None:
    get_rate_limiter().reset()
    await _seed_platforms(db_session)

    product = CanonicalProduct(brand="amul", normalized_name="milk", category="dairy")
    db_session.add(product)
    await db_session.flush()
    sku = CanonicalSKU(
        canonical_product_id=product.id,
        display_title="Amul Taaza Toned Milk",
        brand="amul",
        unit_type=UnitType.ml,
        qty_min_value=500,
        qty_max_value=500,
        pack_count=1,
        total_normalized_qty=500,
    )
    db_session.add(sku)
    await db_session.flush()
    db_session.add_all(
        [
            PlatformSKUMapping(
                platform_id="blinkit",
                catalog_id="blk-1",
                canonical_sku_id=sku.id,
                raw_title="Amul Taaza 500 ml",
                raw_pack_text="500 ml",
                match_source=MatchSource.deterministic,
                confidence_score=1.0,
            ),
            PlatformSKUMapping(
                platform_id="zepto",
                catalog_id="zep-wrong",
                canonical_sku_id=sku.id,
                raw_title="Amul Taaza 500 ml",
                raw_pack_text="500 ml",
                match_source=MatchSource.deterministic,
                confidence_score=1.0,
            ),
        ]
    )
    await db_session.commit()

    fb_payload = {
        "source_canonical_sku_id": str(sku.id),
        "platform_id": "zepto",
        "rejected_catalog_id": "zep-wrong",
    }

    r1 = await client.post("/v1/match/feedback", json=fb_payload, headers={"X-Device-Id": "dev-1"})
    assert r1.status_code == 202
    assert r1.json()["status"] == "pending"
    assert r1.json()["attested_report_count"] == 1

    r1_dup = await client.post(
        "/v1/match/feedback", json=fb_payload, headers={"X-Device-Id": "dev-1"}
    )
    assert r1_dup.status_code == 202
    assert r1_dup.json()["attested_report_count"] == 1
    assert r1_dup.json()["status"] == "pending"

    r2 = await client.post("/v1/match/feedback", json=fb_payload, headers={"X-Device-Id": "dev-2"})
    assert r2.status_code == 202
    assert r2.json()["status"] == "pending"
    assert r2.json()["attested_report_count"] == 2

    r3 = await client.post("/v1/match/feedback", json=fb_payload, headers={"X-Device-Id": "dev-3"})
    assert r3.status_code == 202
    assert r3.json()["status"] == "promoted"
    assert r3.json()["attested_report_count"] == 3

    fb_row = (
        await db_session.execute(
            select(MatchFeedbackQueue).where(
                MatchFeedbackQueue.id == uuid.UUID(r3.json()["feedback_id"])
            )
        )
    ).scalar_one()
    assert fb_row.status == FeedbackStatus.promoted

    anti_rows = (await db_session.execute(select(AntiMergePair))).scalars().all()
    assert len(anti_rows) == 1

    cluster_resp = await client.post(
        "/v1/match/cluster",
        json={
            "query": "amul taaza",
            "results_by_platform": {
                "blinkit": [
                    {
                        "catalog_id": "blk-1",
                        "raw_title": "Amul Taaza 500 ml",
                        "raw_pack_text": "500 ml",
                    }
                ],
                "zepto": [
                    {
                        "catalog_id": "zep-wrong",
                        "raw_title": "Amul Taaza 500 ml",
                        "raw_pack_text": "500 ml",
                    }
                ],
            },
        },
    )
    assert cluster_resp.status_code == 200
    assert len(cluster_resp.json()["clusters"]) == 2


@pytest.mark.asyncio
async def test_inline_local_ce_clusters_cold_request_and_persists_to_tier0(
    client: AsyncClient, db_session: AsyncSession
) -> None:
    from app.matching.providers import LocalCrossEncoderJudgeProvider

    get_rate_limiter().reset()
    await _seed_platforms(db_session)

    batch_calls = 0

    def fake_batch_scorer(pairs: list[tuple[str, str]]) -> list[float]:
        nonlocal batch_calls
        batch_calls += 1
        return [0.94 if "Pears" in a else 0.03 for a, _b in pairs]

    inline_judge = LocalCrossEncoderJudgeProvider(
        threshold=0.75,
        inline_enabled=True,
        batch_scorer=fake_batch_scorer,
    )
    app.dependency_overrides[get_match_judge_provider] = lambda: inline_judge
    blk_pears = {
        "catalog_id": "blk-pears",
        "raw_title": "Pears Pure And Gentle Body Wash",
        "raw_pack_text": "750 ml",
        "brand": "Pears",
    }
    ins_pears = {
        "catalog_id": "ins-pears",
        "raw_title": "Pears Pure & Gentle Shower Gel SuperSaver XL Pump Bottle",
        "raw_pack_text": "750 ml",
        "brand": "Pears",
    }
    payload = {
        "query": "pears real",
        "results_by_platform": {
            "blinkit": [
                blk_pears,
                {
                    "catalog_id": "blk-guava",
                    "raw_title": "Real Fruit Power Guava Juice",
                    "raw_pack_text": "1 L",
                    "brand": "Real",
                },
            ],
            "instamart": [
                ins_pears,
                {
                    "catalog_id": "ins-grape",
                    "raw_title": "Real Fruit Power Grape Juice",
                    "raw_pack_text": "1 L",
                    "brand": "Real",
                },
            ],
        },
    }
    try:
        r1 = await client.post("/v1/match/cluster", json=payload)
        assert r1.status_code == 200
        d1 = r1.json()
        # Request 1 already gets accurate inline clusters: Pears merged, Guava != Grape separated
        assert len(d1["clusters"]) == 3
        assert batch_calls == 1

        # Request 2: Pears hits Tier 0 canonical cache (canonical_sku_id populated)
        r2 = await client.post(
            "/v1/match/cluster",
            json={
                "query": "pears",
                "results_by_platform": {
                    "blinkit": [blk_pears],
                    "instamart": [ins_pears],
                },
            },
        )
        assert r2.status_code == 200
        d2 = r2.json()
        assert d2["match_freshness"] == "canonical"
        assert len(d2["clusters"]) == 1
        assert d2["clusters"][0]["canonical_sku_id"] is not None
        # Zero additional model calls on Tier 0 hit!
        assert batch_calls == 1
    finally:
        app.dependency_overrides.pop(get_match_judge_provider, None)
