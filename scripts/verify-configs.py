#!/usr/bin/env python3
import argparse
import copy
import json
import re
import sys
from pathlib import Path
from urllib.parse import urlparse

from jsonschema import Draft202012Validator

REPO_ROOT = Path(__file__).resolve().parent.parent
SCHEMA_PATH = REPO_ROOT / "contracts" / "configs" / "schema.v1.json"
PROVIDERS_DIR = REPO_ROOT / "contracts" / "configs" / "providers"

EXPECTED_PLATFORMS = (
    "blinkit",
    "zepto",
    "instamart",
    "bbnow",
    "flipkart_minutes",
    "amazon_now",
    "jiomart",
)
M1_ENABLED = {"blinkit", "zepto", "instamart", "bbnow"}
M2_DISABLED = {"flipkart_minutes", "amazon_now", "jiomart"}
ORDER_HISTORY_DISABLED = {"amazon_now", "bbnow"}
READ_ONLY_CART_POLL_DISABLED = {"instamart", "blinkit", "zepto"}
REQUIRED_NAV_SCHEMES = {
    "https",
    "upi",
    "tez",
    "gpay",
    "phonepe",
    "paytmmp",
    "credpay",
    "bhim",
}
FORBIDDEN_KEYS = {
    "field_path_overrides",
    "javascript",
    "js",
    "script",
    "eval",
    "extract_js",
}
PLATFORM_EXCLUSIVE_SUBSTRINGS = {
    "LOGIN_REQUIRED": "zepto",
    "locationNotSet": "flipkart_minutes",
    "Sign in to Amazon to continue": "amazon_now",
    "dc change": "flipkart_minutes",
}


def load_json(path: Path) -> dict:
    with path.open("r", encoding="utf-8") as fh:
        return json.load(fh)


def find_forbidden_keys(node: object, path: str = "$") -> list[str]:
    errors: list[str] = []
    if isinstance(node, dict):
        for key, value in node.items():
            current = f"{path}.{key}"
            if key in FORBIDDEN_KEYS:
                errors.append(f"forbidden key '{key}' at {current}")
            errors.extend(find_forbidden_keys(value, current))
    elif isinstance(node, list):
        for idx, item in enumerate(node):
            errors.extend(find_forbidden_keys(item, f"{path}[{idx}]"))
    return errors


def url_origin(url: str) -> str:
    parsed = urlparse(url)
    return f"{parsed.scheme}://{parsed.netloc}"


def parse_version_tuple(raw: str) -> tuple[int, ...] | None:
    if not re.fullmatch(r"\d+(?:\.\d+)*", raw):
        return None
    return tuple(int(part) for part in raw.split("."))


def validate_config(
    config: dict,
    validator: Draft202012Validator,
    expected_platform_id: str | None = None,
) -> list[str]:
    errors: list[str] = []

    errors.extend(find_forbidden_keys(config))

    for err in sorted(validator.iter_errors(config), key=lambda e: list(e.path)):
        loc = ".".join(str(p) for p in err.path) or "$"
        errors.append(f"schema error at {loc}: {err.message}")

    if errors:
        return errors

    platform_id = config["platform_id"]
    if expected_platform_id and platform_id != expected_platform_id:
        errors.append(
            f"platform_id '{platform_id}' does not match filename '{expected_platform_id}'"
        )

    allowed_origins = set(config["allowed_origins"])
    for origin in config["failover"]["retry_origins"]:
        if origin not in allowed_origins:
            errors.append(
                f"failover.retry_origins entry '{origin}' is not in allowed_origins"
            )

    deep_links = config["deep_links"]
    for field in ("app_home_url", "fallback_web_url"):
        origin = url_origin(deep_links[field])
        if origin not in allowed_origins:
            errors.append(
                f"deep_links.{field} origin '{origin}' is not in allowed_origins"
            )
    for candidate in deep_links["checkout_candidates"]:
        origin = url_origin(candidate)
        if origin not in allowed_origins:
            errors.append(
                f"deep_links.checkout_candidates origin '{origin}' is not in allowed_origins"
            )

    for knob_name, knob in config["knobs"].items():
        if knob["type"] == "int":
            if knob["min"] > knob["max"]:
                errors.append(f"knob '{knob_name}' has min > max")
            if not (knob["min"] <= knob["value"] <= knob["max"]):
                errors.append(
                    f"knob '{knob_name}' value {knob['value']} outside [{knob['min']}, {knob['max']}]"
                )
        elif knob["type"] == "regex":
            try:
                compiled = re.compile(knob["pattern"])
            except re.error as exc:
                errors.append(f"knob '{knob_name}' has invalid regex: {exc}")
                continue
            if not compiled.fullmatch(knob["value"]):
                errors.append(
                    f"knob '{knob_name}' value '{knob['value']}' does not match pattern '{knob['pattern']}'"
                )
            if "min_floor" in knob:
                if not compiled.fullmatch(knob["min_floor"]):
                    errors.append(
                        f"knob '{knob_name}' min_floor '{knob['min_floor']}' does not match pattern '{knob['pattern']}'"
                    )
                else:
                    val_ver = parse_version_tuple(knob["value"])
                    floor_ver = parse_version_tuple(knob["min_floor"])
                    if val_ver is not None and floor_ver is not None:
                        width = max(len(val_ver), len(floor_ver))
                        padded_val = val_ver + (0,) * (width - len(val_ver))
                        padded_floor = floor_ver + (0,) * (width - len(floor_ver))
                        if padded_val < padded_floor:
                            errors.append(
                                f"knob '{knob_name}' value '{knob['value']}' is below min_floor '{knob['min_floor']}'"
                            )

    allow_schemes = set(config["webview_rules"]["allow_navigation_schemes"])
    missing_schemes = sorted(REQUIRED_NAV_SCHEMES - allow_schemes)
    if missing_schemes:
        errors.append(
            f"webview_rules.allow_navigation_schemes missing required schemes: {missing_schemes}"
        )

    all_substrings = (
        config["auth_signals"]["expired_body_substrings"]
        + config["failover"]["trigger_body_substrings"]
    )
    for needle in all_substrings:
        owner = PLATFORM_EXCLUSIVE_SUBSTRINGS.get(needle)
        if owner is not None and owner != platform_id:
            errors.append(
                f"cross-store error string bleed: '{needle}' belongs to '{owner}', found in '{platform_id}'"
            )

    caps = config["capabilities"]
    if caps["supports_coupons"] is not False:
        errors.append("capabilities.supports_coupons must be false")
    if caps["supports_direct_cod"] is not False:
        errors.append("capabilities.supports_direct_cod must be false")
    expected_history = platform_id not in ORDER_HISTORY_DISABLED
    if caps["supports_order_history"] is not expected_history:
        errors.append(
            f"capabilities.supports_order_history must be {expected_history} for '{platform_id}'"
        )
    if platform_id in READ_ONLY_CART_POLL_DISABLED and caps["supports_read_only_cart_poll"]:
        errors.append(
            f"capabilities.supports_read_only_cart_poll must be false for '{platform_id}'"
        )

    if platform_id in M1_ENABLED and not config["enabled"]:
        errors.append(f"M1 provider '{platform_id}' must have enabled=true")
    if platform_id in M2_DISABLED and config["enabled"]:
        errors.append(f"M2 provider '{platform_id}' must have enabled=false")

    return errors


def verify_all(validator: Draft202012Validator) -> int:
    actual = sorted(p.stem for p in PROVIDERS_DIR.glob("*.json"))
    expected = sorted(EXPECTED_PLATFORMS)
    if actual != expected:
        print(
            f"FAIL: provider files mismatch. expected={expected}, actual={actual}",
            file=sys.stderr,
        )
        return 1

    failed = 0
    for platform_id in EXPECTED_PLATFORMS:
        path = PROVIDERS_DIR / f"{platform_id}.json"
        config = load_json(path)
        errors = validate_config(config, validator, expected_platform_id=platform_id)
        if errors:
            failed += 1
            print(f"FAIL: {path.name}", file=sys.stderr)
            for err in errors:
                print(f"  - {err}", file=sys.stderr)
        else:
            print(f"OK: {path.name}")

    if failed:
        return 1
    print(f"Verified {len(EXPECTED_PLATFORMS)}/{len(EXPECTED_PLATFORMS)} provider configs.")
    return 0


def run_self_test(validator: Draft202012Validator) -> int:
    base_zepto = load_json(PROVIDERS_DIR / "zepto.json")
    base_flipkart = load_json(PROVIDERS_DIR / "flipkart_minutes.json")

    cases: list[tuple[str, dict, str]] = []

    bad_knob = copy.deepcopy(base_zepto)
    bad_knob["knobs"]["searchPageCount"]["value"] = 99
    cases.append(("invalid_knob_bounds", bad_knob, "outside"))

    bad_regex = copy.deepcopy(base_zepto)
    bad_regex["knobs"]["appVersion"]["value"] = "not-a-version"
    cases.append(("invalid_regex_knob", bad_regex, "does not match pattern"))

    missing_fees = copy.deepcopy(base_zepto)
    del missing_fees["fee_slabs"]
    cases.append(("missing_fee_slabs", missing_fees, "fee_slabs"))

    bad_retry = copy.deepcopy(base_flipkart)
    bad_retry["failover"]["retry_origins"] = ["https://evil.example.com"]
    cases.append(("non_allowlisted_retry_origin", bad_retry, "allowed_origins"))

    forbidden_key = copy.deepcopy(base_zepto)
    forbidden_key["field_path_overrides"] = {"price": "$.x"}
    cases.append(("forbidden_field_path_overrides", forbidden_key, "field_path_overrides"))

    missing_upi = copy.deepcopy(base_zepto)
    missing_upi["webview_rules"]["allow_navigation_schemes"] = ["https"]
    cases.append(("missing_upi_schemes", missing_upi, "missing required schemes"))

    bleed = copy.deepcopy(base_flipkart)
    bleed["auth_signals"]["expired_body_substrings"].append("LOGIN_REQUIRED")
    cases.append(("cross_store_error_bleed", bleed, "cross-store error string bleed"))

    below_floor = copy.deepcopy(base_zepto)
    below_floor["knobs"]["appVersion"]["value"] = "17.9.0"
    cases.append(("below_min_floor_version", below_floor, "below min_floor"))

    failed = 0
    for name, payload, expected_substr in cases:
        errors = validate_config(payload, validator)
        if not any(expected_substr in err for err in errors):
            failed += 1
            print(
                f"FAIL self-test '{name}': expected error containing '{expected_substr}', got {errors}",
                file=sys.stderr,
            )
        else:
            print(f"OK self-test: {name}")

    if failed:
        return 1
    print(f"Passed {len(cases)}/{len(cases)} negative validation self-tests.")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Validate SmartSaver provider configs.")
    parser.add_argument(
        "--self-test",
        action="store_true",
        help="Run negative validation self-tests.",
    )
    args = parser.parse_args()

    schema = load_json(SCHEMA_PATH)
    Draft202012Validator.check_schema(schema)
    validator = Draft202012Validator(schema)

    status = verify_all(validator)
    if status != 0:
        return status
    if args.self_test:
        return run_self_test(validator)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
