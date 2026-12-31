#!/usr/bin/env python3
"""Upload local fine-tuned ONNX INT8 models to a HuggingFace Hub repo for cloud deployment.

Usage:
    HF_TOKEN=hf_xxx uv run --extra local-ml python scripts/upload_models_hf.py \
        --repo-id <your-hf-username>/smartsaver-sku-matcher-v2 \
        --private

Once uploaded, deploy with zero weights in Git by setting:
    MATCH_JUDGE_PROVIDER=local_ce
    LOCAL_CE_MODEL=<your-hf-username>/smartsaver-sku-matcher-v2
    LOCAL_CE_ONNX_FILE=gte_modernbert_149m_v2/model_int8.onnx
    LOCAL_CE_TOKENIZER_FILE=gte_modernbert_149m_v2/tokenizer.json
    LOCAL_CE_THRESHOLD=0.75

To switch to the 3x-faster DeBERTa-v3-xsmall model in production, change only:
    LOCAL_CE_ONNX_FILE=deberta_v3_xsmall_71m_v2/model_int8.onnx
    LOCAL_CE_TOKENIZER_FILE=deberta_v3_xsmall_71m_v2/tokenizer.json
    LOCAL_CE_THRESHOLD=0.25
"""

import argparse
import os
import sys
from pathlib import Path

MODELS_ROOT = Path(__file__).resolve().parents[1] / "models"
DEFAULT_SUBDIRS = ("gte_modernbert_149m_v2", "deberta_v3_xsmall_71m_v2")


def main() -> None:
    parser = argparse.ArgumentParser(description="Upload SmartSaver ONNX INT8 models to HF Hub")
    parser.add_argument(
        "--repo-id",
        required=True,
        help="Target HuggingFace Hub repo id, e.g. username/smartsaver-sku-matcher-v2",
    )
    parser.add_argument(
        "--private",
        action="store_true",
        default=True,
        help="Create/keep the HuggingFace repository private (default: True)",
    )
    parser.add_argument(
        "--public",
        action="store_true",
        help="Make the HuggingFace repository public",
    )
    parser.add_argument(
        "--models",
        nargs="+",
        default=list(DEFAULT_SUBDIRS),
        help="Model subdirectories under backend/models/ to upload",
    )
    args = parser.parse_args()

    from huggingface_hub import HfApi

    token = os.environ.get("HF_TOKEN") or None
    api = HfApi(token=token)
    is_private = not args.public

    api.create_repo(repo_id=args.repo_id, repo_type="model", private=is_private, exist_ok=True)
    print(f"Target HF repo ready: https://huggingface.co/{args.repo_id} (private={is_private})")

    for subdir in args.models:
        folder = MODELS_ROOT / subdir
        onnx_path = folder / "model_int8.onnx"
        tok_path = folder / "tokenizer.json"
        if not onnx_path.exists() or not tok_path.exists():
            print(f"ERROR: Missing model_int8.onnx or tokenizer.json in {folder}", file=sys.stderr)
            sys.exit(1)

        print(f"Uploading {subdir}/ ({onnx_path.stat().st_size / (1024 * 1024):.1f} MB)...")
        api.upload_folder(
            folder_path=str(folder),
            path_in_repo=subdir,
            repo_id=args.repo_id,
            repo_type="model",
            allow_patterns=[
                "model_int8.onnx",
                "tokenizer.json",
                "tokenizer_config.json",
                "metrics.json",
            ],
        )
        print(f"  Uploaded {subdir}/ cleanly.")

    print("\nAll requested models uploaded! Configure backend deployment with:")
    print("  MATCH_JUDGE_PROVIDER=local_ce")
    print(f"  LOCAL_CE_MODEL={args.repo_id}")
    print("  LOCAL_CE_ONNX_FILE=gte_modernbert_149m_v2/model_int8.onnx")
    print("  LOCAL_CE_TOKENIZER_FILE=gte_modernbert_149m_v2/tokenizer.json")
    print("  LOCAL_CE_THRESHOLD=0.75")


if __name__ == "__main__":
    main()
