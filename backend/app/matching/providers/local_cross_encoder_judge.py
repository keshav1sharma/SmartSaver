import asyncio
import math
import threading
from collections.abc import Callable
from typing import Any

from app.matching.parser import compare_parsed_skus, parse_sku
from app.matching.providers.base import (
    JudgeCandidatePair,
    JudgeVerdict,
    MatchJudgeProvider,
    sanitize_title_for_prompt,
)

DEFAULT_LOCAL_CE_MODEL = "Alibaba-NLP/gte-reranker-modernbert-base"
DEFAULT_LOCAL_CE_ONNX_FILE = "onnx/model_int8.onnx"
DEFAULT_LOCAL_CE_THRESHOLD = 0.92


def format_sku_for_cross_encoder(title: str, pack: str = "", brand: str = "") -> str:
    clean_title = sanitize_title_for_prompt(title, max_len=200)
    clean_pack = sanitize_title_for_prompt(pack, max_len=64)
    clean_brand = sanitize_title_for_prompt(brand, max_len=64)
    if clean_brand and not clean_title.lower().startswith(clean_brand.lower()):
        clean_title = f"{clean_brand} {clean_title}"
    if clean_pack and clean_pack.lower() not in clean_title.lower():
        return f"{clean_title} ({clean_pack})"
    return clean_title


def _sigmoid(logit: float) -> float:
    clamped = max(-60.0, min(60.0, logit))
    return 1.0 / (1.0 + math.exp(-clamped))


class _OnnxCrossEncoderRuntime:
    """Thread-safe ONNX Runtime + Rust tokenizers wrapper for CPU cross-encoder scoring."""

    def __init__(
        self,
        model_id: str,
        onnx_file: str,
        max_length: int = 128,
        num_threads: int = 4,
        cache_dir: str | None = None,
    ) -> None:
        import numpy as np
        import onnxruntime as ort
        from huggingface_hub import hf_hub_download
        from tokenizers import Tokenizer

        model_path = hf_hub_download(
            repo_id=model_id,
            filename=onnx_file,
            cache_dir=cache_dir,
        )
        tokenizer_path = hf_hub_download(
            repo_id=model_id,
            filename="tokenizer.json",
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
        with self._infer_lock:
            enc = self._tokenizer.encode(text_a, text_b)
            feeds: dict[str, Any] = {
                "input_ids": self._np.array([enc.ids], dtype=self._np.int64),
                "attention_mask": self._np.array([enc.attention_mask], dtype=self._np.int64),
            }
            if "token_type_ids" in self._input_names:
                feeds["token_type_ids"] = self._np.array([enc.type_ids], dtype=self._np.int64)
            outputs = self._session.run(None, feeds)
        logit = float(self._np.asarray(outputs[0]).reshape(-1)[0])
        return _sigmoid(logit)


_RUNTIME_CACHE_LOCK = threading.Lock()
_RUNTIME_CACHE: dict[tuple[str, str, int, int, str | None], _OnnxCrossEncoderRuntime] = {}


def _get_or_load_runtime(
    model_id: str,
    onnx_file: str,
    max_length: int,
    num_threads: int,
    cache_dir: str | None,
) -> _OnnxCrossEncoderRuntime:
    key = (model_id, onnx_file, max_length, num_threads, cache_dir)
    with _RUNTIME_CACHE_LOCK:
        runtime = _RUNTIME_CACHE.get(key)
        if runtime is None:
            runtime = _OnnxCrossEncoderRuntime(
                model_id=model_id,
                onnx_file=onnx_file,
                max_length=max_length,
                num_threads=num_threads,
                cache_dir=cache_dir,
            )
            _RUNTIME_CACHE[key] = runtime
        return runtime


def clear_local_ce_runtime_cache() -> None:
    with _RUNTIME_CACHE_LOCK:
        _RUNTIME_CACHE.clear()


class LocalCrossEncoderJudgeProvider(MatchJudgeProvider):
    """Zero-API-cost local CPU cross-encoder judge backed by ONNX Runtime."""

    provider_name = "local_ce"
    estimated_cost_per_call_usd = 0.0

    def __init__(
        self,
        model_id: str = DEFAULT_LOCAL_CE_MODEL,
        onnx_file: str = DEFAULT_LOCAL_CE_ONNX_FILE,
        threshold: float = DEFAULT_LOCAL_CE_THRESHOLD,
        max_length: int = 128,
        num_threads: int = 4,
        cache_dir: str | None = None,
        scorer: Callable[[str, str], float] | None = None,
    ) -> None:
        self.model_id = model_id
        self.onnx_file = onnx_file
        self.threshold = threshold
        self.max_length = max_length
        self.num_threads = num_threads
        self.cache_dir = cache_dir
        self._scorer = scorer

    def _score_sync(self, text_a: str, text_b: str) -> float:
        if self._scorer is not None:
            return float(self._scorer(text_a, text_b))
        runtime = _get_or_load_runtime(
            model_id=self.model_id,
            onnx_file=self.onnx_file,
            max_length=self.max_length,
            num_threads=self.num_threads,
            cache_dir=self.cache_dir,
        )
        return runtime.score_pair(text_a, text_b)

    async def judge_pair(self, pair: JudgeCandidatePair) -> JudgeVerdict:
        # Enforce deterministic quantity, brand, and conflict guards before CPU inference.
        parsed_a = parse_sku(pair.title_a, pair.pack_a, pair.brand_a or None)
        parsed_b = parse_sku(pair.title_b, pair.pack_b, pair.brand_b or None)
        guard = compare_parsed_skus(parsed_a, parsed_b, min_name_similarity=0.0)
        if not guard.compatible:
            return JudgeVerdict(
                is_match=False,
                confidence=0.0,
                reason=f"local_ce_guard:{guard.rejection_reason}",
                estimated_cost_usd=0.0,
            )

        text_a = format_sku_for_cross_encoder(pair.title_a, pair.pack_a, pair.brand_a)
        text_b = format_sku_for_cross_encoder(pair.title_b, pair.pack_b, pair.brand_b)

        try:
            prob = await asyncio.to_thread(self._score_sync, text_a, text_b)
        except ModuleNotFoundError as exc:
            return JudgeVerdict(
                is_match=False,
                confidence=0.0,
                reason=f"local_ce_missing_dependency:{exc.name}",
                estimated_cost_usd=0.0,
            )
        except Exception as exc:
            return JudgeVerdict(
                is_match=False,
                confidence=0.0,
                reason=f"local_ce_error:{type(exc).__name__}",
                estimated_cost_usd=0.0,
            )

        is_match = prob >= self.threshold
        return JudgeVerdict(
            is_match=is_match,
            confidence=round(max(0.0, min(1.0, prob)), 4),
            reason="local_ce_match" if is_match else "local_ce_below_threshold",
            estimated_cost_usd=0.0,
        )
