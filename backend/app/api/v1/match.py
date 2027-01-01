from typing import Annotated

from fastapi import APIRouter, BackgroundTasks, Depends, status
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import Settings, get_settings
from app.db.session import get_db_session, get_session_factory
from app.matching.clusterer import (
    background_enrich_cold_pairs,
    cluster_search_results,
    persist_verified_matches,
    resolve_basket_items,
    submit_match_feedback,
)
from app.matching.providers import (
    DailySpendGuard,
    GeminiMatchJudgeProvider,
    LocalCrossEncoderJudgeProvider,
    MatchJudgeProvider,
    NoopMatchJudgeProvider,
    OpenAIMatchJudgeProvider,
    get_daily_spend_guard,
)
from app.schemas.match import (
    MatchClusterRequest,
    MatchClusterResponse,
    MatchFeedbackRequest,
    MatchFeedbackResponse,
    MatchResolveRequest,
    MatchResolveResponse,
)
from app.security.attestation import AttestationResult, verify_attestation
from app.security.rate_limit import rate_limit_dependency

router = APIRouter(
    prefix="/match",
    tags=["match"],
    dependencies=[Depends(rate_limit_dependency)],
)


def get_match_judge_provider(
    settings: Annotated[Settings, Depends(get_settings)],
) -> MatchJudgeProvider:
    provider = settings.match_judge_provider.lower()
    if provider == "local_ce":
        return LocalCrossEncoderJudgeProvider(
            model_id=settings.match_judge_model or settings.local_ce_model,
            onnx_file=settings.local_ce_onnx_file,
            tokenizer_file=settings.local_ce_tokenizer_file,
            threshold=settings.local_ce_threshold,
            max_length=settings.local_ce_max_length,
            num_threads=settings.local_ce_num_threads,
            cache_dir=settings.local_ce_cache_dir,
            symmetric=settings.local_ce_symmetric,
            inline_enabled=settings.local_ce_inline_enabled,
            batch_size=settings.local_ce_batch_size,
        )
    if provider == "openai":
        return OpenAIMatchJudgeProvider(
            api_key=settings.openai_api_key,
            model=settings.match_judge_model or settings.openai_judge_model,
        )
    if provider == "gemini":
        return GeminiMatchJudgeProvider(
            api_key=settings.gemini_api_key,
            model=settings.match_judge_model or settings.gemini_judge_model,
        )
    return NoopMatchJudgeProvider()


@router.post("/cluster", response_model=MatchClusterResponse)
async def match_cluster(
    payload: MatchClusterRequest,
    background_tasks: BackgroundTasks,
    session: Annotated[AsyncSession, Depends(get_db_session)],
    settings: Annotated[Settings, Depends(get_settings)],
    judge: Annotated[MatchJudgeProvider, Depends(get_match_judge_provider)],
    spend_guard: Annotated[DailySpendGuard, Depends(get_daily_spend_guard)],
    _attestation: Annotated[AttestationResult, Depends(verify_attestation)],
) -> MatchClusterResponse:
    if spend_guard.daily_cap_usd != settings.match_daily_usd_cap:
        spend_guard.configure(settings.match_daily_usd_cap)

    response, cold_pairs, pre_verified = await cluster_search_results(
        session,
        payload,
        judge=judge,
        inline_pair_limit=settings.local_ce_inline_max_pairs,
    )
    if pre_verified:
        # Persist inline-verified matches before returning so serverless runtimes
        # (e.g. Cloud Run with request-based CPU throttling) never drop Tier-0 writes.
        await persist_verified_matches(session, pre_verified)
    if cold_pairs:
        background_tasks.add_task(
            background_enrich_cold_pairs,
            cold_pairs,
            judge,
            spend_guard,
            get_session_factory(),
        )
    return response


@router.post("/resolve", response_model=MatchResolveResponse)
async def match_resolve(
    payload: MatchResolveRequest,
    session: Annotated[AsyncSession, Depends(get_db_session)],
    _attestation: Annotated[AttestationResult, Depends(verify_attestation)],
) -> MatchResolveResponse:
    return await resolve_basket_items(session, payload)


@router.post(
    "/feedback",
    response_model=MatchFeedbackResponse,
    status_code=status.HTTP_202_ACCEPTED,
)
async def match_feedback(
    payload: MatchFeedbackRequest,
    session: Annotated[AsyncSession, Depends(get_db_session)],
    attestation: Annotated[AttestationResult, Depends(verify_attestation)],
) -> MatchFeedbackResponse:
    return await submit_match_feedback(session, payload, attestation.device_hash)
