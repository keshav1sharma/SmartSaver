import uuid
from dataclasses import dataclass

from sqlalchemy import delete, or_, select, tuple_
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from app.db.models import (
    AntiMergePair,
    CanonicalProduct,
    CanonicalSKU,
    FeedbackStatus,
    MatchFeedbackQueue,
    MatchSource,
    PlatformSKUMapping,
)
from app.matching.parser import ParsedSKU, compare_parsed_skus, parse_sku
from app.matching.providers.base import (
    DailySpendGuard,
    JudgeCandidatePair,
    MatchJudgeProvider,
)
from app.schemas.match import (
    ClusterOffer,
    MatchCluster,
    MatchClusterRequest,
    MatchClusterResponse,
    MatchFeedbackRequest,
    MatchFeedbackResponse,
    MatchResolveRequest,
    MatchResolveResponse,
    RawPlatformItem,
    ResolvedItemResult,
)

MAX_COLD_PAIRS_PER_SEARCH = 10


@dataclass(frozen=True)
class _IndexedItem:
    platform_id: str
    item: RawPlatformItem


def _anti_merge_key(
    p_a: str, c_a: str, p_b: str, c_b: str
) -> tuple[tuple[str, str], tuple[str, str]]:
    left = (p_a, c_a)
    right = (p_b, c_b)
    return (left, right) if left <= right else (right, left)


async def _fetch_anti_merge_set(
    session: AsyncSession, keys: list[tuple[str, str]]
) -> set[tuple[tuple[str, str], tuple[str, str]]]:
    if not keys:
        return set()
    stmt = select(AntiMergePair).where(
        or_(
            tuple_(AntiMergePair.platform_a, AntiMergePair.catalog_id_a).in_(keys),
            tuple_(AntiMergePair.platform_b, AntiMergePair.catalog_id_b).in_(keys),
        )
    )
    rows = (await session.execute(stmt)).scalars().all()
    return {
        _anti_merge_key(r.platform_a, r.catalog_id_a, r.platform_b, r.catalog_id_b)
        for r in rows
    }


def _is_anti_merged(
    anti_merge_set: set[tuple[tuple[str, str], tuple[str, str]]],
    p_a: str,
    c_a: str,
    p_b: str,
    c_b: str,
) -> bool:
    return _anti_merge_key(p_a, c_a, p_b, c_b) in anti_merge_set


def _collect_cold_pairs(
    unmapped: list[_IndexedItem],
    parsed_map: dict[tuple[str, str], ParsedSKU],
    anti_merge_set: set[tuple[tuple[str, str], tuple[str, str]]],
    limit: int = MAX_COLD_PAIRS_PER_SEARCH,
) -> list[JudgeCandidatePair]:
    pairs: list[JudgeCandidatePair] = []
    n = len(unmapped)
    for i in range(n):
        if len(pairs) >= limit:
            break
        a = unmapped[i]
        pa = parsed_map[(a.platform_id, a.item.catalog_id)]
        for j in range(i + 1, n):
            if len(pairs) >= limit:
                break
            b = unmapped[j]
            if a.platform_id == b.platform_id:
                continue
            if _is_anti_merged(
                anti_merge_set,
                a.platform_id,
                a.item.catalog_id,
                b.platform_id,
                b.item.catalog_id,
            ):
                continue
            pb = parsed_map[(b.platform_id, b.item.catalog_id)]
            cmp = compare_parsed_skus(pa, pb, min_name_similarity=50.0)
            if cmp.compatible:
                pairs.append(
                    JudgeCandidatePair(
                        platform_a=a.platform_id,
                        catalog_id_a=a.item.catalog_id,
                        title_a=a.item.raw_title,
                        pack_a=a.item.raw_pack_text,
                        platform_b=b.platform_id,
                        catalog_id_b=b.item.catalog_id,
                        title_b=b.item.raw_title,
                        pack_b=b.item.raw_pack_text,
                        brand_a=a.item.brand or "",
                        brand_b=b.item.brand or "",
                    )
                )
    return pairs


async def cluster_search_results(
    session: AsyncSession,
    request: MatchClusterRequest,
) -> tuple[MatchClusterResponse, list[JudgeCandidatePair]]:
    all_items: list[_IndexedItem] = []
    keys: list[tuple[str, str]] = []
    for platform_id, items in request.results_by_platform.items():
        for item in items:
            all_items.append(_IndexedItem(platform_id=platform_id, item=item))
            keys.append((platform_id, item.catalog_id))

    if not keys:
        return MatchClusterResponse(clusters=[], match_freshness="canonical"), []

    mapping_stmt = (
        select(PlatformSKUMapping, CanonicalSKU)
        .join(CanonicalSKU, PlatformSKUMapping.canonical_sku_id == CanonicalSKU.id)
        .where(tuple_(PlatformSKUMapping.platform_id, PlatformSKUMapping.catalog_id).in_(keys))
    )
    mapping_rows = (await session.execute(mapping_stmt)).all()
    anti_merge_set = await _fetch_anti_merge_set(session, keys)

    tier0_by_key: dict[tuple[str, str], tuple[PlatformSKUMapping, CanonicalSKU]] = {
        (m.platform_id, m.catalog_id): (m, sku) for m, sku in mapping_rows
    }

    canonical_groups: dict[uuid.UUID, list[tuple[_IndexedItem, CanonicalSKU]]] = {}
    unmapped: list[_IndexedItem] = []

    for indexed in all_items:
        k = (indexed.platform_id, indexed.item.catalog_id)
        hit = tier0_by_key.get(k)
        if hit is not None:
            _, sku = hit
            group = canonical_groups.setdefault(sku.id, [])
            blocked = any(
                _is_anti_merged(
                    anti_merge_set,
                    indexed.platform_id,
                    indexed.item.catalog_id,
                    existing.platform_id,
                    existing.item.catalog_id,
                )
                for existing, _ in group
            )
            if not blocked:
                group.append((indexed, sku))
                continue
        unmapped.append(indexed)

    clusters: list[MatchCluster] = []
    for sku_id, members in canonical_groups.items():
        rep_sku = members[0][1]
        pack_summary = (
            f"{rep_sku.pack_count} x {rep_sku.qty_max_value} {rep_sku.unit_type.value}"
            if rep_sku.pack_count > 1
            else f"{rep_sku.qty_max_value} {rep_sku.unit_type.value}"
        )
        clusters.append(
            MatchCluster(
                canonical_sku_id=sku_id,
                display_title=rep_sku.display_title,
                pack_summary=pack_summary,
                offers=[
                    ClusterOffer(
                        platform_id=m.platform_id,
                        catalog_id=m.item.catalog_id,
                        match_type="exact",
                    )
                    for m, _ in members
                ],
            )
        )

    if not unmapped:
        return MatchClusterResponse(clusters=clusters, match_freshness="canonical"), []

    parsed_map: dict[tuple[str, str], ParsedSKU] = {
        (idx.platform_id, idx.item.catalog_id): parse_sku(
            idx.item.raw_title, idx.item.raw_pack_text, idx.item.brand
        )
        for idx in unmapped
    }

    tier1_groups: list[tuple[_IndexedItem, ParsedSKU, list[tuple[_IndexedItem, str]]]] = []
    for idx in unmapped:
        parsed = parsed_map[(idx.platform_id, idx.item.catalog_id)]
        placed = False
        for _rep_item, rep_parsed, tier1_members in tier1_groups:
            if any(
                _is_anti_merged(
                    anti_merge_set,
                    idx.platform_id,
                    idx.item.catalog_id,
                    m.platform_id,
                    m.item.catalog_id,
                )
                for m, _ in tier1_members
            ):
                continue
            cmp = compare_parsed_skus(parsed, rep_parsed, min_name_similarity=75.0)
            if cmp.compatible and cmp.match_type is not None:
                tier1_members.append((idx, cmp.match_type))
                placed = True
                break
        if not placed:
            tier1_groups.append((idx, parsed, [(idx, "exact")]))

    for _rep_item, rep_parsed, tier1_members in tier1_groups:
        best_title = max(
            (m.item.raw_title for m, _ in tier1_members),
            key=lambda t: (
                bool(rep_parsed.brand and t.lower().startswith(rep_parsed.brand.lower())),
                bool(rep_parsed.brand and rep_parsed.brand.lower() in t.lower()),
                len(t),
            ),
        )
        clusters.append(
            MatchCluster(
                canonical_sku_id=None,
                display_title=best_title,
                pack_summary=rep_parsed.pack_summary,
                offers=[
                    ClusterOffer(
                        platform_id=m.platform_id,
                        catalog_id=m.item.catalog_id,
                        match_type="pack_variance" if mt == "pack_variance" else "exact",
                    )
                    for m, mt in tier1_members
                ],
            )
        )

    cold_pairs = _collect_cold_pairs(unmapped, parsed_map, anti_merge_set)
    return MatchClusterResponse(clusters=clusters, match_freshness="provisional"), cold_pairs


async def background_enrich_cold_pairs(
    pairs: list[JudgeCandidatePair],
    judge: MatchJudgeProvider,
    spend_guard: DailySpendGuard,
    session_factory: async_sessionmaker[AsyncSession],
) -> None:
    if not pairs:
        return

    async with session_factory() as session:
        for pair in pairs[:MAX_COLD_PAIRS_PER_SEARCH]:
            if not spend_guard.try_reserve(judge.estimated_cost_per_call_usd):
                break

            verdict = await judge.judge_pair(pair)
            if not verdict.is_match:
                continue

            parsed_a = parse_sku(pair.title_a, pair.pack_a, pair.brand_a or None)
            existing_stmt = select(PlatformSKUMapping).where(
                or_(
                    tuple_(PlatformSKUMapping.platform_id, PlatformSKUMapping.catalog_id)
                    == (pair.platform_a, pair.catalog_id_a),
                    tuple_(PlatformSKUMapping.platform_id, PlatformSKUMapping.catalog_id)
                    == (pair.platform_b, pair.catalog_id_b),
                )
            )
            existing_rows = (await session.execute(existing_stmt)).scalars().all()
            if existing_rows:
                sku_id = existing_rows[0].canonical_sku_id
            else:
                product = CanonicalProduct(
                    brand=parsed_a.brand or "generic",
                    normalized_name=parsed_a.normalized_name,
                    category="grocery",
                    attributes_json={},
                )
                session.add(product)
                await session.flush()

                sku = CanonicalSKU(
                    canonical_product_id=product.id,
                    display_title=pair.title_a,
                    brand=parsed_a.brand or "generic",
                    unit_type=parsed_a.unit_type,
                    qty_min_value=parsed_a.qty_min_value,
                    qty_max_value=parsed_a.qty_max_value,
                    pack_count=parsed_a.pack_count,
                    total_normalized_qty=parsed_a.total_normalized_qty,
                )
                session.add(sku)
                await session.flush()
                sku_id = sku.id

            for platform_id, catalog_id, title, pack in (
                (pair.platform_a, pair.catalog_id_a, pair.title_a, pair.pack_a),
                (pair.platform_b, pair.catalog_id_b, pair.title_b, pair.pack_b),
            ):
                stmt = (
                    pg_insert(PlatformSKUMapping)
                    .values(
                        platform_id=platform_id,
                        catalog_id=catalog_id,
                        canonical_sku_id=sku_id,
                        raw_title=title[:512],
                        raw_pack_text=pack[:128],
                        match_source=MatchSource.llm_judge,
                        confidence_score=verdict.confidence,
                    )
                    .on_conflict_do_nothing(index_elements=["platform_id", "catalog_id"])
                )
                await session.execute(stmt)

        await session.commit()


async def resolve_basket_items(
    session: AsyncSession,
    request: MatchResolveRequest,
) -> MatchResolveResponse:
    keys = [(item.platform_id, item.catalog_id) for item in request.items]
    src_stmt = select(PlatformSKUMapping).where(
        tuple_(PlatformSKUMapping.platform_id, PlatformSKUMapping.catalog_id).in_(keys)
    )
    src_rows = (await session.execute(src_stmt)).scalars().all()
    src_by_key = {(r.platform_id, r.catalog_id): r.canonical_sku_id for r in src_rows}

    sku_ids = list(set(src_by_key.values()))
    targets_by_sku: dict[uuid.UUID, dict[str, str]] = {}
    if sku_ids:
        tgt_stmt = select(PlatformSKUMapping).where(
            PlatformSKUMapping.canonical_sku_id.in_(sku_ids),
            PlatformSKUMapping.platform_id.in_(request.target_platforms),
        )
        tgt_rows = (await session.execute(tgt_stmt)).scalars().all()
        for row in tgt_rows:
            targets_by_sku.setdefault(row.canonical_sku_id, {})[row.platform_id] = row.catalog_id

    results: list[ResolvedItemResult] = []
    for item in request.items:
        sku_id = src_by_key.get((item.platform_id, item.catalog_id))
        resolved_map = dict(targets_by_sku.get(sku_id, {})) if sku_id else {}
        needs_search = [p for p in request.target_platforms if p not in resolved_map]
        parsed = parse_sku(item.raw_title, item.raw_pack_text)
        query_parts = [p for p in (parsed.brand, parsed.normalized_name, parsed.pack_summary) if p]
        results.append(
            ResolvedItemResult(
                source_platform_id=item.platform_id,
                source_catalog_id=item.catalog_id,
                canonical_sku_id=sku_id,
                resolved_catalog_ids=resolved_map,
                needs_search_platforms=needs_search,
                normalized_search_query=" ".join(query_parts).strip(),
            )
        )

    return MatchResolveResponse(items=results)


async def submit_match_feedback(
    session: AsyncSession,
    request: MatchFeedbackRequest,
    device_hash: str,
) -> MatchFeedbackResponse:
    stmt = select(MatchFeedbackQueue).where(
        MatchFeedbackQueue.source_canonical_sku_id == request.source_canonical_sku_id,
        MatchFeedbackQueue.platform_id == request.platform_id,
        MatchFeedbackQueue.rejected_catalog_id == request.rejected_catalog_id,
    )
    existing = (await session.execute(stmt)).scalar_one_or_none()

    if existing is None:
        entry = MatchFeedbackQueue(
            source_canonical_sku_id=request.source_canonical_sku_id,
            platform_id=request.platform_id,
            rejected_catalog_id=request.rejected_catalog_id,
            chosen_catalog_id=request.chosen_catalog_id,
            attested_device_hashes=[device_hash],
            attested_report_count=1,
            status=FeedbackStatus.pending,
        )
        session.add(entry)
        await session.commit()
        await session.refresh(entry)
        return MatchFeedbackResponse(
            feedback_id=entry.id,
            status=entry.status.value,
            attested_report_count=entry.attested_report_count,
        )

    hashes = list(existing.attested_device_hashes)
    if device_hash not in hashes:
        hashes.append(device_hash)
        existing.attested_device_hashes = hashes
        existing.attested_report_count = len(hashes)

    if request.chosen_catalog_id and not existing.chosen_catalog_id:
        existing.chosen_catalog_id = request.chosen_catalog_id

    if existing.attested_report_count >= 3 and existing.status != FeedbackStatus.promoted:
        existing.status = FeedbackStatus.promoted

        sibling_stmt = select(PlatformSKUMapping).where(
            PlatformSKUMapping.canonical_sku_id == request.source_canonical_sku_id
        )
        siblings = (await session.execute(sibling_stmt)).scalars().all()
        for sibling in siblings:
            if (sibling.platform_id, sibling.catalog_id) == (
                request.platform_id,
                request.rejected_catalog_id,
            ):
                continue
            left, right = _anti_merge_key(
                request.platform_id,
                request.rejected_catalog_id,
                sibling.platform_id,
                sibling.catalog_id,
            )
            anti_stmt = (
                pg_insert(AntiMergePair)
                .values(
                    platform_a=left[0],
                    catalog_id_a=left[1],
                    platform_b=right[0],
                    catalog_id_b=right[1],
                    reason="quorum_feedback_promoted",
                )
                .on_conflict_do_nothing(
                    index_elements=["platform_a", "catalog_id_a", "platform_b", "catalog_id_b"]
                )
            )
            await session.execute(anti_stmt)

        await session.execute(
            delete(PlatformSKUMapping).where(
                PlatformSKUMapping.platform_id == request.platform_id,
                PlatformSKUMapping.catalog_id == request.rejected_catalog_id,
                PlatformSKUMapping.canonical_sku_id == request.source_canonical_sku_id,
            )
        )

        if existing.chosen_catalog_id:
            upsert_stmt = (
                pg_insert(PlatformSKUMapping)
                .values(
                    platform_id=request.platform_id,
                    catalog_id=existing.chosen_catalog_id,
                    canonical_sku_id=request.source_canonical_sku_id,
                    raw_title="Quorum corrected SKU",
                    raw_pack_text="",
                    match_source=MatchSource.quorum_corrected,
                    confidence_score=1.0,
                )
                .on_conflict_do_nothing(index_elements=["platform_id", "catalog_id"])
            )
            await session.execute(upsert_stmt)

    await session.commit()
    await session.refresh(existing)
    return MatchFeedbackResponse(
        feedback_id=existing.id,
        status=existing.status.value,
        attested_report_count=existing.attested_report_count,
    )
