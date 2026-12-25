import json
from pathlib import Path

from app.matching.parser import compare_parsed_skus, parse_sku

EVAL_PATH = (
    Path(__file__).resolve().parents[2] / "contracts" / "eval" / "indian_grocery_pairs.jsonl"
)


def test_indian_grocery_eval_benchmark() -> None:
    lines = [line for line in EVAL_PATH.read_text(encoding="utf-8").splitlines() if line.strip()]
    assert len(lines) == 200

    pairs = [json.loads(line) for line in lines]
    total_correct = 0
    conflict_pairs_total = 0
    conflict_false_merges = 0

    for row in pairs:
        pa = parse_sku(row["title_a"], row["pack_a"])
        pb = parse_sku(row["title_b"], row["pack_b"])
        res = compare_parsed_skus(pa, pb, min_name_similarity=70.0)

        if res.compatible == row["expected_match"]:
            total_correct += 1

        if row["expected_match"] is False and row.get("conflict_axis") not in (
            None,
            "quantity_mismatch",
            "brand_mismatch",
        ):
            conflict_pairs_total += 1
            if res.compatible:
                conflict_false_merges += 1

    precision = total_correct / len(pairs)
    assert conflict_pairs_total > 0
    assert conflict_false_merges == 0, f"Found {conflict_false_merges} toxic conflict false merges"
    assert precision >= 0.95, f"Pack-size precision {precision:.2%} below 95%"
