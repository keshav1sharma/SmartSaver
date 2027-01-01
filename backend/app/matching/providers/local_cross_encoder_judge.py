import asyncio
import math
import threading
from collections.abc import Callable
from pathlib import Path
from typing import Any

from app.db.models import UnitType
from app.matching.parser import _strip_promos, compare_parsed_skus, parse_sku
from app.matching.providers.base import (
    JudgeCandidatePair,
    JudgeVerdict,
    MatchJudgeProvider,
    sanitize_title_for_prompt,
)

DEFAULT_LOCAL_CE_MODEL = "keshav8k/smartsaver-sku-matcher-v2"
DEFAULT_LOCAL_CE_ONNX_FILE = "gte_modernbert_149m_v2/model_int8.onnx"
DEFAULT_LOCAL_CE_TOKENIZER_FILE = "gte_modernbert_149m_v2/tokenizer.json"
DEFAULT_LOCAL_CE_THRESHOLD = 0.75

_BACKEND_ROOT = Path(__file__).resolve().parents[3]
_REPO_ROOT = _BACKEND_ROOT.parent


def _canonical_unit_str(title: str, pack: str, brand: str) -> str:
    parsed = parse_sku(title, pack, brand or None)
    qty = parsed.qty_min_value
    tot = parsed.total_normalized_qty
    if parsed.unit_type == UnitType.g:
        if parsed.pack_count > 1:
            return f"{parsed.pack_count} x {qty} g ({tot} g)"
        if tot >= 1000 and tot % 100 == 0:
            kg = tot / 1000.0
            return f"{kg:g} kg"
        return f"{tot} g"
    if parsed.unit_type == UnitType.ml:
        if parsed.pack_count > 1:
            return f"{parsed.pack_count} x {qty} ml ({tot} ml)"
        if tot >= 1000 and tot % 100 == 0:
            ltr = tot / 1000.0
            return f"{ltr:g} L"
        return f"{tot} ml"
    if parsed.unit_type == UnitType.bunch:
        return f"{tot} bunch"
    if tot > 1:
        return f"{tot} pcs"
    return pack or "1 pc"


def format_sku_for_cross_encoder(title: str, pack: str = "", brand: str = "") -> str:
    """Format a SKU pair input using the canonicalized v2 representation (`Title | unit`)."""
    clean_title = sanitize_title_for_prompt(title, max_len=200)
    clean_pack = sanitize_title_for_prompt(pack, max_len=64)
    clean_brand = sanitize_title_for_prompt(brand, max_len=64)
    if clean_brand and not clean_title.lower().startswith(clean_brand.lower()):
        clean_title = f"{clean_brand} {clean_title}"
    stripped_title, _, _ = _strip_promos(clean_title)
    stripped_pack, _, _ = _strip_promos(clean_pack)
    unit_str = _canonical_unit_str(stripped_title, stripped_pack, clean_brand)
    return f"{stripped_title} | {unit_str}"


def _sigmoid(logit: float) -> float:
    clamped = max(-60.0, min(60.0, logit))
    return 1.0 / (1.0 + math.exp(-clamped))


def _find_local_model_dir(model_id: str) -> Path | None:
    """Return an existing local directory if model_id points to a local path, else None."""
    raw = Path(model_id).expanduser()
    candidates = [raw]
    if not raw.is_absolute():
        candidates.extend([_BACKEND_ROOT / raw, _REPO_ROOT / raw])
    for cand in candidates:
        if cand.is_dir():
            return cand.resolve()
    return None


def _resolve_local_file(base_dir: Path, requested: str, fallbacks: tuple[str, ...]) -> Path:
    for rel in (requested, Path(requested).name, *fallbacks):
        p = base_dir / rel
        if p.is_file():
            return p
    raise FileNotFoundError(f"Could not locate '{requested}' inside local model dir '{base_dir}'")


def resolve_local_ce_files(
    model_id: str,
    onnx_file: str,
    tokenizer_file: str = DEFAULT_LOCAL_CE_TOKENIZER_FILE,
    cache_dir: str | None = None,
) -> tuple[str, str]:
    """Resolve ONNX model and tokenizer paths from a local directory or HuggingFace Hub repo."""
    local_dir = _find_local_model_dir(model_id)
    if local_dir is not None:
        model_path = _resolve_local_file(
            local_dir,
            onnx_file,
            fallbacks=("model_int8.onnx", "onnx/model_int8.onnx", "model.onnx"),
        )
        tokenizer_path = _resolve_local_file(
            local_dir,
            tokenizer_file,
            fallbacks=("tokenizer.json", "onnx/tokenizer.json"),
        )
        return str(model_path), str(tokenizer_path)

    from huggingface_hub import hf_hub_download

    model_path_str = hf_hub_download(
        repo_id=model_id,
        filename=onnx_file,
        cache_dir=cache_dir,
    )
    tokenizer_path_str = hf_hub_download(
        repo_id=model_id,
        filename=tokenizer_file,
        cache_dir=cache_dir,
    )
    return str(model_path_str), str(tokenizer_path_str)


class _OnnxCrossEncoderRuntime:
    """Thread-safe ONNX Runtime + Rust tokenizers wrapper for CPU cross-encoder scoring."""

    def __init__(
        self,
        model_id: str,
        onnx_file: str,
        tokenizer_file: str = DEFAULT_LOCAL_CE_TOKENIZER_FILE,
        max_length: int = 128,
        num_threads: int = 4,
        cache_dir: str | None = None,
    ) -> None:
        import numpy as np
        import onnxruntime as ort
        from tokenizers import Tokenizer

        model_path, tokenizer_path = resolve_local_ce_files(
            model_id=model_id,
            onnx_file=onnx_file,
            tokenizer_file=tokenizer_file,
            cache_dir=cache_dir,
        )

        opts = ort.SessionOptions()
        opts.intra_op_num_threads = max(1, num_threads)
        opts.inter_op_num_threads = 1

        self._np = np
        self._session: Any = ort.InferenceSession(
            model_path,
            sess_options=opts,
            providers=["CPUExecutionProvider"],
        )
        self._input_names: tuple[str, ...] = tuple(i.name for i in self._session.get_inputs())

        tok = Tokenizer.from_file(tokenizer_path)
        tok.enable_truncation(max_length=max_length)
        pad_id = tok.token_to_id("<pad>")
        pad_token = "<pad>"
        if pad_id is None:
            pad_id = tok.token_to_id("[PAD]")
            pad_token = "[PAD]"
        if pad_id is None:
            pad_id = 0
            pad_token = "<pad>"
        tok.enable_padding(pad_id=pad_id, pad_token=pad_token)
        self._tokenizer: Any = tok
        self._infer_lock = threading.Lock()

    def score_pair(self, text_a: str, text_b: str) -> float:
        return self.score_pairs_batch([(text_a, text_b)], batch_size=1)[0]

    def score_pairs_batch(
        self,
        pairs: list[tuple[str, str]],
        batch_size: int = 16,
    ) -> list[float]:
        if not pairs:
            return []
        step = max(1, batch_size)
        probs: list[float] = []
        with self._infer_lock:
            for start in range(0, len(pairs), step):
                chunk = pairs[start : start + step]
                encs = self._tokenizer.encode_batch(chunk)
                feeds: dict[str, Any] = {
                    "input_ids": self._np.array([e.ids for e in encs], dtype=self._np.int64),
                    "attention_mask": self._np.array(
                        [e.attention_mask for e in encs], dtype=self._np.int64
                    ),
                }
                if "token_type_ids" in self._input_names:
                    feeds["token_type_ids"] = self._np.array(
                        [e.type_ids for e in encs], dtype=self._np.int64
                    )
                outputs = self._session.run(None, feeds)
                logits = self._np.asarray(outputs[0]).reshape(-1)
                probs.extend(_sigmoid(float(x)) for x in logits)
        return probs


_RUNTIME_CACHE_LOCK = threading.Lock()
_RUNTIME_CACHE: dict[tuple[str, str, str, int, int, str | None], _OnnxCrossEncoderRuntime] = {}


def _get_or_load_runtime(
    model_id: str,
    onnx_file: str,
    tokenizer_file: str,
    max_length: int,
    num_threads: int,
    cache_dir: str | None,
) -> _OnnxCrossEncoderRuntime:
    key = (model_id, onnx_file, tokenizer_file, max_length, num_threads, cache_dir)
    with _RUNTIME_CACHE_LOCK:
        runtime = _RUNTIME_CACHE.get(key)
        if runtime is None:
            runtime = _OnnxCrossEncoderRuntime(
                model_id=model_id,
                onnx_file=onnx_file,
                tokenizer_file=tokenizer_file,
                max_length=max_length,
                num_threads=num_threads,
                cache_dir=cache_dir,
            )
            _RUNTIME_CACHE[key] = runtime
        return runtime


def clear_local_ce_runtime_cache() -> None:
    with _RUNTIME_CACHE_LOCK:
        _RUNTIME_CACHE.clear()


def warmup_local_ce_runtime(
    model_id: str = DEFAULT_LOCAL_CE_MODEL,
    onnx_file: str = DEFAULT_LOCAL_CE_ONNX_FILE,
    tokenizer_file: str = DEFAULT_LOCAL_CE_TOKENIZER_FILE,
    max_length: int = 128,
    num_threads: int = 4,
    cache_dir: str | None = None,
) -> None:
    """Eagerly load the ONNX session and run one tiny dummy inference pass at startup."""
    runtime = _get_or_load_runtime(
        model_id=model_id,
        onnx_file=onnx_file,
        tokenizer_file=tokenizer_file,
        max_length=max_length,
        num_threads=num_threads,
        cache_dir=cache_dir,
    )
    runtime.score_pair("Amul Taaza Milk | 500 ml", "Amul Taaza Toned Milk | 500 ml")


class LocalCrossEncoderJudgeProvider(MatchJudgeProvider):
    """Zero-API-cost local CPU cross-encoder judge backed by ONNX Runtime."""

    provider_name = "local_ce"
    estimated_cost_per_call_usd = 0.0

    def __init__(
        self,
        model_id: str = DEFAULT_LOCAL_CE_MODEL,
        onnx_file: str = DEFAULT_LOCAL_CE_ONNX_FILE,
        tokenizer_file: str = DEFAULT_LOCAL_CE_TOKENIZER_FILE,
        threshold: float = DEFAULT_LOCAL_CE_THRESHOLD,
        max_length: int = 128,
        num_threads: int = 4,
        cache_dir: str | None = None,
        symmetric: bool = False,
        inline_enabled: bool = True,
        batch_size: int = 16,
        scorer: Callable[[str, str], float] | None = None,
        batch_scorer: Callable[[list[tuple[str, str]]], list[float]] | None = None,
    ) -> None:
        self.model_id = model_id
        self.onnx_file = onnx_file
        self.tokenizer_file = tokenizer_file
        self.threshold = threshold
        self.max_length = max_length
        self.num_threads = num_threads
        self.cache_dir = cache_dir
        self.symmetric = symmetric
        self.supports_inline_clustering = inline_enabled
        self.batch_size = max(1, batch_size)
        self._scorer = scorer
        self._batch_scorer = batch_scorer

    def _score_batch_once_sync(self, pairs: list[tuple[str, str]]) -> list[float]:
        if self._batch_scorer is not None:
            return [float(x) for x in self._batch_scorer(pairs)]
        if self._scorer is not None:
            return [float(self._scorer(a, b)) for a, b in pairs]
        runtime = _get_or_load_runtime(
            model_id=self.model_id,
            onnx_file=self.onnx_file,
            tokenizer_file=self.tokenizer_file,
            max_length=self.max_length,
            num_threads=self.num_threads,
            cache_dir=self.cache_dir,
        )
        return runtime.score_pairs_batch(pairs, batch_size=self.batch_size)

    def _score_batch_sync(self, pairs: list[tuple[str, str]]) -> list[float]:
        if not pairs:
            return []
        if not self.symmetric:
            return self._score_batch_once_sync(pairs)
        reversed_pairs = [(b, a) for a, b in pairs]
        combined = self._score_batch_once_sync(pairs + reversed_pairs)
        n = len(pairs)
        return [0.5 * (combined[i] + combined[n + i]) for i in range(n)]

    async def judge_pair(self, pair: JudgeCandidatePair) -> JudgeVerdict:
        return (await self.judge_pairs_batch([pair]))[0]

    async def judge_pairs_batch(
        self, pairs: list[JudgeCandidatePair]
    ) -> list[JudgeVerdict]:
        if not pairs:
            return []

        verdicts: list[JudgeVerdict | None] = [None] * len(pairs)
        to_score_indices: list[int] = []
        to_score_texts: list[tuple[str, str]] = []

        # Enforce deterministic quantity, brand, and conflict guards before CPU inference.
        for idx, pair in enumerate(pairs):
            parsed_a = parse_sku(pair.title_a, pair.pack_a, pair.brand_a or None)
            parsed_b = parse_sku(pair.title_b, pair.pack_b, pair.brand_b or None)
            guard = compare_parsed_skus(parsed_a, parsed_b, min_name_similarity=0.0)
            if not guard.compatible:
                verdicts[idx] = JudgeVerdict(
                    is_match=False,
                    confidence=0.0,
                    reason=f"local_ce_guard:{guard.rejection_reason}",
                    estimated_cost_usd=0.0,
                )
            else:
                to_score_indices.append(idx)
                to_score_texts.append(
                    (
                        format_sku_for_cross_encoder(pair.title_a, pair.pack_a, pair.brand_a),
                        format_sku_for_cross_encoder(pair.title_b, pair.pack_b, pair.brand_b),
                    )
                )

        if to_score_texts:
            try:
                probs = await asyncio.to_thread(self._score_batch_sync, to_score_texts)
            except ModuleNotFoundError as exc:
                err_verdict = JudgeVerdict(
                    is_match=False,
                    confidence=0.0,
                    reason=f"local_ce_missing_dependency:{exc.name}",
                    estimated_cost_usd=0.0,
                )
                for idx in to_score_indices:
                    verdicts[idx] = err_verdict
            except Exception as exc:
                err_verdict = JudgeVerdict(
                    is_match=False,
                    confidence=0.0,
                    reason=f"local_ce_error:{type(exc).__name__}",
                    estimated_cost_usd=0.0,
                )
                for idx in to_score_indices:
                    verdicts[idx] = err_verdict
            else:
                for idx, prob in zip(to_score_indices, probs, strict=True):
                    is_match = prob >= self.threshold
                    verdicts[idx] = JudgeVerdict(
                        is_match=is_match,
                        confidence=round(max(0.0, min(1.0, prob)), 4),
                        reason="local_ce_match" if is_match else "local_ce_below_threshold",
                        estimated_cost_usd=0.0,
                    )

        return [
            v
            if v is not None
            else JudgeVerdict(
                is_match=False,
                confidence=0.0,
                reason="local_ce_error:MissingVerdict",
                estimated_cost_usd=0.0,
            )
            for v in verdicts
        ]
