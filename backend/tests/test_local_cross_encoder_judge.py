import pytest

from app.api.v1.match import get_match_judge_provider
from app.config import Settings
from app.matching.providers import (
    DEFAULT_LOCAL_CE_MODEL,
    DEFAULT_LOCAL_CE_ONNX_FILE,
    DEFAULT_LOCAL_CE_THRESHOLD,
    JudgeCandidatePair,
    LocalCrossEncoderJudgeProvider,
    format_sku_for_cross_encoder,
)


def test_format_sku_for_cross_encoder_deduplicates_brand_and_pack() -> None:
    assert (
        format_sku_for_cross_encoder("Pasteurised Butter", "500 g", "Amul")
        == "Amul Pasteurised Butter (500 g)"
    )
    assert (
        format_sku_for_cross_encoder("Amul Butter 500 g", "500 g", "Amul")
        == "Amul Butter 500 g"
    )
    assert (
        format_sku_for_cross_encoder("<script>Tata Salt</script>", "1 kg", "Tata")
        == "Tata scriptTata Salt/script (1 kg)"
    )


@pytest.mark.asyncio
async def test_local_ce_judge_matches_and_rejects_on_threshold() -> None:
    seen_inputs: list[tuple[str, str]] = []

    def fake_scorer(text_a: str, text_b: str) -> float:
        seen_inputs.append((text_a, text_b))
        return 0.96 if "Butter" in text_a else 0.78

    judge = LocalCrossEncoderJudgeProvider(threshold=0.92, scorer=fake_scorer)
    assert judge.provider_name == "local_ce"
    assert judge.estimated_cost_per_call_usd == 0.0

    match_pair = JudgeCandidatePair(
        platform_a="blinkit",
        catalog_id_a="b-1",
        title_a="Amul Pasteurised Butter",
        pack_a="500 g",
        brand_a="Amul",
        platform_b="zepto",
        catalog_id_b="z-1",
        title_b="Amul Butter",
        pack_b="500 gm",
        brand_b="Amul",
    )
    verdict_ok = await judge.judge_pair(match_pair)
    assert verdict_ok.is_match is True
    assert verdict_ok.confidence == 0.96
    assert verdict_ok.reason == "local_ce_match"
    assert verdict_ok.estimated_cost_usd == 0.0

    flavour_mismatch = JudgeCandidatePair(
        platform_a="blinkit",
        catalog_id_a="b-2",
        title_a="Real Fruit Power Guava Juice",
        pack_a="1 ltr",
        brand_a="Real",
        platform_b="bbnow",
        catalog_id_b="bb-2",
        title_b="Real Fruit Power Grape Juice",
        pack_b="1 L",
        brand_b="Real",
    )
    verdict_no = await judge.judge_pair(flavour_mismatch)
    assert verdict_no.is_match is False
    assert verdict_no.confidence == 0.78
    assert verdict_no.reason == "local_ce_below_threshold"
    assert verdict_no.estimated_cost_usd == 0.0
    assert len(seen_inputs) == 2


@pytest.mark.asyncio
async def test_local_ce_judge_short_circuits_on_deterministic_guard() -> None:
    calls = 0

    def spy_scorer(_a: str, _b: str) -> float:
        nonlocal calls
        calls += 1
        return 0.99

    judge = LocalCrossEncoderJudgeProvider(threshold=0.92, scorer=spy_scorer)

    qty_mismatch = JudgeCandidatePair(
        platform_a="blinkit",
        catalog_id_a="b-1",
        title_a="Amul Butter",
        pack_a="100 g",
        brand_a="Amul",
        platform_b="zepto",
        catalog_id_b="z-1",
        title_b="Amul Butter",
        pack_b="500 g",
        brand_b="Amul",
    )
    v_qty = await judge.judge_pair(qty_mismatch)
    assert v_qty.is_match is False
    assert v_qty.reason == "local_ce_guard:quantity_mismatch"

    form_mismatch = JudgeCandidatePair(
        platform_a="blinkit",
        catalog_id_a="b-2",
        title_a="Ariel Top Load Detergent Powder",
        pack_a="2 kg",
        brand_a="Ariel",
        platform_b="instamart",
        catalog_id_b="i-2",
        title_b="Ariel Power Gel Liquid Detergent Top Load",
        pack_b="2 kg",
        brand_b="Ariel",
    )
    v_form = await judge.judge_pair(form_mismatch)
    assert v_form.is_match is False
    assert v_form.reason == "local_ce_guard:conflict:detergent_form"

    # Scorer must never be invoked when deterministic guards reject the pair.
    assert calls == 0


@pytest.mark.asyncio
async def test_local_ce_judge_handles_missing_dependency_and_runtime_errors() -> None:
    def missing_dep(_a: str, _b: str) -> float:
        raise ModuleNotFoundError("No module named 'onnxruntime'", name="onnxruntime")

    def failing_scorer(_a: str, _b: str) -> float:
        raise RuntimeError("corrupt onnx")

    pair = JudgeCandidatePair(
        platform_a="blinkit",
        catalog_id_a="b-1",
        title_a="Tata Salt Iodised",
        pack_a="1 kg",
        platform_b="zepto",
        catalog_id_b="z-1",
        title_b="Tata Salt",
        pack_b="1000 g",
    )

    v_dep = await LocalCrossEncoderJudgeProvider(scorer=missing_dep).judge_pair(pair)
    assert v_dep.is_match is False
    assert v_dep.reason == "local_ce_missing_dependency:onnxruntime"

    v_err = await LocalCrossEncoderJudgeProvider(scorer=failing_scorer).judge_pair(pair)
    assert v_err.is_match is False
    assert v_err.reason == "local_ce_error:RuntimeError"


def test_get_match_judge_provider_factory_wires_local_ce() -> None:
    settings = Settings(
        match_judge_provider="local_ce",
        local_ce_threshold=0.94,
        local_ce_num_threads=2,
    )
    judge = get_match_judge_provider(settings)
    assert isinstance(judge, LocalCrossEncoderJudgeProvider)
    assert judge.model_id == DEFAULT_LOCAL_CE_MODEL
    assert judge.onnx_file == DEFAULT_LOCAL_CE_ONNX_FILE
    assert judge.threshold == 0.94
    assert judge.num_threads == 2

    override = Settings(
        match_judge_provider="local_ce",
        match_judge_model="custom/reranker-model",
    )
    judge_override = get_match_judge_provider(override)
    assert isinstance(judge_override, LocalCrossEncoderJudgeProvider)
    assert judge_override.model_id == "custom/reranker-model"
    assert judge_override.threshold == DEFAULT_LOCAL_CE_THRESHOLD
