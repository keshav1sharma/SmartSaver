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
    JudgeVerdict,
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
DEFAULT_INLINE_MAX_PAIRS = 30
INLINE_BLOCKER_MIN_SIMILARITY = 45.0


@dataclass(frozen=True)
class _IndexedItem:
    platform_id: str
    item: RawPlatformItem


@dataclass(frozen=True)
class _BlockedCandidate:
    similarity_score: float
    match_type: str
    idx_a: int
    idx_b: int
    pair: JudgeCandidatePair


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


def _collect_blocked_candidates(
    unmapped: list[_IndexedItem],
    parsed_map: dict[tuple[str, str], ParsedSKU],
    anti_merge_set: set[tuple[tuple[str, str], tuple[str, str]]],
    min_similarity: float = INLINE_BLOCKER_MIN_SIMILARITY,
) -> list[_BlockedCandidate]:
    """Deterministic fast blocker: eliminates ~98-99% of impossible cross-store pairs in <1 ms."""
    candidates: list[_BlockedCandidate] = []
    n = len(unmapped)
    for i in range(n):
        a = unmapped[i]
        pa = parsed_map[(a.platform_id, a.item.catalog_id)]
        for j in range(i + 1, n):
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
            cmp = compare_parsed_skus(pa, pb, min_name_similarity=min_similarity)
            if cmp.compatible:
                candidates.append(
                    _BlockedCandidate(
                        similarity_score=cmp.similarity_score,
                        match_type=cmp.match_type or "exact",
                        idx_a=i,
                        idx_b=j,
                        pair=JudgeCandidatePair(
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
                        ),
                    )
                )
    candidates.sort(key=lambda c: c.similarity_score, reverse=True)
    return candidates


def _is_runtime_failure_verdict(verdict: JudgeVerdict) -> bool:
    return verdict.reason.startswith(("local_ce_missing_dependency:", "local_ce_error:"))


def _build_cluster_from_members(
    rep_parsed: ParsedSKU,
    members: list[tuple[_IndexedItem, str]],
) -> MatchCluster:
    best_title = max(
        (m.item.raw_title for m, _ in members),
        key=lambda t: (
            bool(rep_parsed.brand and t.lower().startswith(rep_parsed.brand.lower())),
            bool(rep_parsed.brand and rep_parsed.brand.lower() in t.lower()),
            len(t),
        ),
    )
    return MatchCluster(
        canonical_sku_id=None,
        display_title=best_title,
        pack_summary=rep_parsed.pack_summary,
        offers=[
            ClusterOffer(
                platform_id=m.platform_id,
                catalog_id=m.item.catalog_id,
                match_type="pack_variance" if mt == "pack_variance" else "exact",
            )
            for m, mt in members
        ],
    )


async def _cluster_unmapped_inline(
    unmapped: list[_IndexedItem],
    parsed_map: dict[tuple[str, str], ParsedSKU],
    anti_merge_set: set[tuple[tuple[str, str], tuple[str, str]]],
    judge: MatchJudgeProvider,
    inline_pair_limit: int,
) -> tuple[
    list[MatchCluster],
    list[tuple[JudgeCandidatePair, JudgeVerdict]],
    list[JudgeCandidatePair],
] | None:
    """Cluster unmapped items inline via batched local cross-encoder scoring.

    Returns None when the judge hits a runtime/dependency error so caller falls back to Tier 1.
    """
    candidates = _collect_blocked_candidates(
        unmapped, parsed_map, anti_merge_set, min_similarity=INLINE_BLOCKER_MIN_SIMILARITY
    )
    inline_candidates = candidates[: max(0, inline_pair_limit)]
    overflow_pairs = [
        c.pair
        for c in candidates[
            max(0, inline_pair_limit) : max(0, inline_pair_limit) + MAX_COLD_PAIRS_PER_SEARCH
        ]
    ]

    verdicts: list[JudgeVerdict] = []
    if inline_candidates:
        verdicts = await judge.judge_pairs_batch([c.pair for c in inline_candidates])
        if verdicts and all(_is_runtime_failure_verdict(v) for v in verdicts):
            return None

    rejected_keys: set[tuple[tuple[str, str], tuple[str, str]]] = set()
    accepted: list[tuple[float, _BlockedCandidate, JudgeVerdict]] = []
    for cand, verdict in zip(inline_candidates, verdicts, strict=True):
        if verdict.is_match:
            accepted.append((verdict.confidence, cand, verdict))
        else:
            rejected_keys.add(
                _anti_merge_key(
                    cand.pair.platform_a,
                    cand.pair.catalog_id_a,
                    cand.pair.platform_b,
                    cand.pair.catalog_id_b,
                )
            )
    accepted.sort(key=lambda item: item[0], reverse=True)

    # Greedy confidence-ordered clustering with single-store & transitive rejection guards
    cluster_of: list[int] = list(range(len(unmapped)))
    groups: dict[int, list[tuple[int, str]]] = {i: [(i, "exact")] for i in range(len(unmapped))}
    pre_verified: list[tuple[JudgeCandidatePair, JudgeVerdict]] = []

    for _conf, cand, verdict in accepted:
        cid_a = cluster_of[cand.idx_a]
        cid_b = cluster_of[cand.idx_b]
        if cid_a == cid_b:
            pre_verified.append((cand.pair, verdict))
            continue

        members_a = groups[cid_a]
        members_b = groups[cid_b]

        platforms_a = {unmapped[idx].platform_id for idx, _ in members_a}
        platforms_b = {unmapped[idx].platform_id for idx, _ in members_b}
        if platforms_a & platforms_b:
            continue

        conflict = False
        for ia, _ in members_a:
            item_a = unmapped[ia]
            for ib, _ in members_b:
                item_b = unmapped[ib]
                k = _anti_merge_key(
                    item_a.platform_id,
                    item_a.item.catalog_id,
                    item_b.platform_id,
                    item_b.item.catalog_id,
                )
                if k in anti_merge_set or k in rejected_keys:
                    conflict = True
                    break
            if conflict:
                break
        if conflict:
            continue

        # Merge smaller or later group into cid_a
        for ib, mt in members_b:
            is_pv = mt == "pack_variance" or cand.match_type == "pack_variance"
            merged_mt = "pack_variance" if is_pv else "exact"
            groups[cid_a].append((ib, merged_mt))
            cluster_of[ib] = cid_a
        del groups[cid_b]
        pre_verified.append((cand.pair, verdict))

    out_clusters: list[MatchCluster] = []
    for cid in sorted(groups.keys()):
        raw_members = groups[cid]
        rep_item = unmapped[raw_members[0][0]]
        rep_parsed = parsed_map[(rep_item.platform_id, rep_item.item.catalog_id)]
        out_clusters.append(
            _build_cluster_from_members(
                rep_parsed,
                [(unmapped[idx], mt) for idx, mt in raw_members],
            )
        )

    return out_clusters, pre_verified, overflow_pairs


async def cluster_search_results(
    session: AsyncSession,
    request: MatchClusterRequest,
    judge: MatchJudgeProvider | None = None,
    inline_pair_limit: int = DEFAULT_INLINE_MAX_PAIRS,
) -> tuple[
    MatchClusterResponse,
    list[JudgeCandidatePair],
    list[tuple[JudgeCandidatePair, JudgeVerdict]],
]:
    all_items: list[_IndexedItem] = []
    keys: list[tuple[str, str]] = []
    for platform_id, items in request.results_by_platform.items():
        for item in items:
            all_items.append(_IndexedItem(platform_id=platform_id, item=item))
            keys.append((platform_id, item.catalog_id))

    if not keys:
        return MatchClusterResponse(clusters=[], match_freshness="canonical"), [], []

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
        return MatchClusterResponse(clusters=clusters, match_freshness="canonical"), [], []

    parsed_map: dict[tuple[str, str], ParsedSKU] = {
        (idx.platform_id, idx.item.catalog_id): parse_sku(
            idx.item.raw_title, idx.item.raw_pack_text, idx.item.brand
        )
        for idx in unmapped
    }

    if judge is not None and judge.supports_inline_clustering:
        inline_result = await _cluster_unmapped_inline(
            unmapped=unmapped,
            parsed_map=parsed_map,
            anti_merge_set=anti_merge_set,
            judge=judge,
            inline_pair_limit=inline_pair_limit,
        )
        if inline_result is not None:
            inline_clusters, pre_verified, overflow_pairs = inline_result
            clusters.extend(inline_clusters)
            return (
                MatchClusterResponse(clusters=clusters, match_freshness="provisional"),
                overflow_pairs,
                pre_verified,
            )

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
        clusters.append(_build_cluster_from_members(rep_parsed, tier1_members))

    cold_pairs = _collect_cold_pairs(unmapped, parsed_map, anti_merge_set)
    return MatchClusterResponse(clusters=clusters, match_freshness="provisional"), cold_pairs, []


async def _persist_verified_pair(
    session: AsyncSession,
    pair: JudgeCandidatePair,
    verdict: JudgeVerdict,
) -> None:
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


async def persist_verified_matches(
    session: AsyncSession,
    verified_matches: list[tuple[JudgeCandidatePair, JudgeVerdict]],
) -> int:
    """Persist already-verified SKU matches to Tier-0 Postgres tables and commit."""
    persisted = 0
    for pair, verdict in verified_matches:
        if verdict.is_match:
            await _persist_verified_pair(session, pair, verdict)
            persisted += 1
    if persisted:
        await session.commit()
    return persisted


async def background_enrich_cold_pairs(
    pairs: list[JudgeCandidatePair],
    judge: MatchJudgeProvider,
    spend_guard: DailySpendGuard,
    session_factory: async_sessionmaker[AsyncSession],
    pre_verified_matches: list[tuple[JudgeCandidatePair, JudgeVerdict]] | None = None,
) -> None:
    verified = pre_verified_matches or []
    if not pairs and not verified:
        return

    async with session_factory() as session:
        for pair, verdict in verified:
            if verdict.is_match:
                await _persist_verified_pair(session, pair, verdict)

        for pair in pairs[:MAX_COLD_PAIRS_PER_SEARCH]:
            if not spend_guard.try_reserve(judge.estimated_cost_per_call_usd):
                break

            verdict = await judge.judge_pair(pair)
            if not verdict.is_match:
                continue

            await _persist_verified_pair(session, pair, verdict)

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
