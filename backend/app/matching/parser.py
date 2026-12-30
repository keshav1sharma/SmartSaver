import re
from dataclasses import dataclass
from typing import Literal

from rapidfuzz import fuzz

from app.db.models import UnitType

_KNOWN_BRANDS: tuple[str, ...] = tuple(
    sorted(
        {
            "24 mantra",
            "aashirvaad",
            "act ii",
            "act 2",
            "amul",
            "aquafina",
            "ariel",
            "balaji",
            "bb royal",
            "bikaji",
            "bingo",
            "bisleri",
            "bisk farm",
            "britannia",
            "bru",
            "cadbury",
            "catch",
            "chings",
            "ching's",
            "chitale",
            "clinic plus",
            "coca cola",
            "coke",
            "colgate",
            "comfort",
            "daawat",
            "dabur",
            "dairy milk",
            "dark fantasy",
            "dettol",
            "dhara",
            "dove",
            "dr oetker",
            "epigamia",
            "everest",
            "fanta",
            "fortune",
            "frooti",
            "funfoods",
            "gemini",
            "godrej",
            "good knight",
            "govardhan",
            "haldiram",
            "haldiram's",
            "harpic",
            "head & shoulders",
            "heinz",
            "himalaya",
            "huggies",
            "id",
            "india gate",
            "johnson's",
            "kellogg's",
            "kelloggs",
            "kinder",
            "kinley",
            "kissan",
            "kitkat",
            "knorr",
            "kohinoor",
            "kurkure",
            "lays",
            "lay's",
            "lifebuoy",
            "lipton",
            "lizol",
            "lux",
            "maaza",
            "maggi",
            "mccain",
            "mdh",
            "milky mist",
            "mother dairy",
            "mtr",
            "nandini",
            "nescafe",
            "nestle",
            "nivea",
            "organic india",
            "oreo",
            "pampers",
            "pantene",
            "paper boat",
            "parle",
            "parle-g",
            "patanjali",
            "pepsi",
            "pepsodent",
            "pril",
            "quaker",
            "real",
            "red label",
            "rin",
            "saffola",
            "saras",
            "sensodyne",
            "slice",
            "sprite",
            "stayfree",
            "suhana",
            "sundrop",
            "sunfeast",
            "sunsilk",
            "surf excel",
            "taj mahal",
            "tata",
            "tata salt",
            "tata sampann",
            "tata tea",
            "thums up",
            "tide",
            "tropicana",
            "vaseline",
            "veeba",
            "verka",
            "vim",
            "wheel",
            "whisper",
            "yippee",
        },
        key=len,
        reverse=True,
    )
)

_BRAND_ALIASES: dict[str, str] = {
    "coca cola": "coke",
    "haldiram's": "haldiram",
    "lay's": "lays",
    "kellogg's": "kelloggs",
    "johnson's": "johnsons",
    "ching's": "chings",
    "act ii": "act 2",
    "dairy milk": "cadbury",
    "tata salt": "tata",
    "tata sampann": "tata",
    "tata tea": "tata",
}

_PHRASE_SYNONYMS: tuple[tuple[re.Pattern[str], str], ...] = (
    (re.compile(r"\bwhole\s+wheat\s+flour\b"), "atta"),
    (re.compile(r"\bgram\s+flour\b"), "besan"),
    (re.compile(r"\bcottage\s+cheese\b"), "paneer"),
    (re.compile(r"\bflattened\s+rice\b"), "poha"),
    (re.compile(r"\bkadi\s+patta\b"), "curry leaves"),
    (re.compile(r"\bkali\s+mirch\b"), "black pepper"),
)

_TOKEN_SYNONYMS: dict[str, str] = {
    "aata": "atta",
    "dahi": "curd",
    "jeera": "cumin",
    "haldi": "turmeric",
    "suji": "semolina",
    "sooji": "semolina",
    "rava": "semolina",
    "namak": "salt",
    "cheeni": "sugar",
    "chini": "sugar",
    "dhaniya": "coriander",
    "pudina": "mint",
    "leaves": "leaf",
}

_STOPWORDS: frozenset[str] = frozenset(
    {"fresh", "pack", "pouch", "bottle", "jar", "box", "tin", "tetra", "of", "with", "and", "the"}
)

_UNIT_PATTERN = (
    r"(?:kgs?|kilograms?|gms?|grams?|g|ltrs?|litres?|liters?|l|millilitres?|milliliters?|ml|"
    r"pieces?|pcs?|pc|packs?|units?|pouches?|pouch|sachets?|sachet|bars?|bar|"
    r"tablets?|tablet|capsules?|capsule|eggs?|egg|bunches?|bunch)"
)

_PROMO_PAREN_RE = re.compile(
    rf"\(\s*\+?\s*(\d+(?:\.\d+)?)\s*({_UNIT_PATTERN})\s*(?:free|extra)\s*\)",
    re.IGNORECASE,
)
_PROMO_PLUS_RE = re.compile(
    rf"(?:\+|with)\s*(\d+(?:\.\d+)?)\s*({_UNIT_PATTERN})\s*(?:free|extra)\b",
    re.IGNORECASE,
)
_PROMO_SUFFIX_RE = re.compile(
    rf"\b(\d+(?:\.\d+)?)\s*({_UNIT_PATTERN})\s*(?:free|extra)\b",
    re.IGNORECASE,
)
_PROMO_PCT_RE = re.compile(r"(?:\+?\s*\d+\s*%\s*extra|\bbuy\s+\d+\s+get\s+\d+\s+free\b)", re.I)

_RANGE_RE = re.compile(
    rf"(\d+(?:\.\d+)?)\s*({_UNIT_PATTERN})?\s*(?:[-–]|\bto\b)\s*(\d+(?:\.\d+)?)\s*({_UNIT_PATTERN})\b",
    re.IGNORECASE,
)
_MULTIPACK_FRONT_RE = re.compile(
    rf"(\d+)\s*[xX×*]\s*(\d+(?:\.\d+)?)\s*({_UNIT_PATTERN})\b",
    re.IGNORECASE,
)
_MULTIPACK_BACK_RE = re.compile(
    rf"(\d+(?:\.\d+)?)\s*({_UNIT_PATTERN})\s*[xX×*]\s*(\d+)\b",
    re.IGNORECASE,
)
_PACK_OF_RE = re.compile(r"\b(?:pack|set|combo|box)\s+of\s+(\d+)\b", re.IGNORECASE)
_SINGLE_UNIT_RE = re.compile(rf"(\d+(?:\.\d+)?)\s*({_UNIT_PATTERN})\b", re.IGNORECASE)

_OIL_KEYWORDS_RE = re.compile(
    r"\b(?:oil|sunflower|mustard|groundnut|soyabean|soybean|rice\s*bran|olive|coconut|sesame|til|palm)\b",
    re.IGNORECASE,
)

_NON_ALNUM_RE = re.compile(r"[^a-z0-9\s]+")
_MULTI_SPACE_RE = re.compile(r"\s+")


@dataclass(frozen=True)
class ParsedSKU:
    brand: str
    normalized_name: str
    unit_type: UnitType
    qty_min_value: int
    qty_max_value: int
    pack_count: int
    total_normalized_qty: int
    promo_extra_qty: int
    promo_unit_type: UnitType | None
    conflict_tags: dict[str, str]
    is_oil: bool
    pack_summary: str
    strict_count: bool = False


@dataclass(frozen=True)
class ComparisonResult:
    compatible: bool
    match_type: Literal["exact", "pack_variance"] | None
    rejection_reason: str | None
    similarity_score: float


def _normalize_unit(raw_unit: str) -> tuple[UnitType, int]:
    u = raw_unit.lower().strip()
    if u in {"kg", "kgs", "kilogram", "kilograms"}:
        return UnitType.g, 1000
    if u in {"g", "gm", "gms", "gram", "grams"}:
        return UnitType.g, 1
    if u in {"l", "ltr", "ltrs", "litre", "litres", "liter", "liters"}:
        return UnitType.ml, 1000
    if u in {"ml", "millilitre", "millilitres", "milliliter", "milliliters"}:
        return UnitType.ml, 1
    if u in {"bunch", "bunches"}:
        return UnitType.bunch, 1
    return UnitType.pc, 1


def _strip_promos(text: str) -> tuple[str, int, UnitType | None]:
    promo_qty = 0
    promo_unit: UnitType | None = None
    cleaned = text

    for pattern in (_PROMO_PAREN_RE, _PROMO_PLUS_RE, _PROMO_SUFFIX_RE):
        match = pattern.search(cleaned)
        if match:
            val = float(match.group(1))
            unit_type, mult = _normalize_unit(match.group(2))
            promo_qty = max(1, round(val * mult))
            promo_unit = unit_type
            cleaned = cleaned[: match.start()] + " " + cleaned[match.end() :]
            break

    cleaned = _PROMO_PCT_RE.sub(" ", cleaned)
    return _MULTI_SPACE_RE.sub(" ", cleaned).strip(), promo_qty, promo_unit


def _extract_quantity(
    raw_pack_text: str, raw_title: str
) -> tuple[UnitType, int, int, int, int, str]:
    sources = [s for s in (raw_pack_text.strip(), raw_title.strip()) if s]
    pack_count_hint = 1
    for src in sources:
        if m_pack := _PACK_OF_RE.search(src):
            pack_count_hint = max(1, int(m_pack.group(1)))
            break

    for src in sources:
        if m := _RANGE_RE.search(src):
            u2, mult2 = _normalize_unit(m.group(4))
            if m.group(2):
                u1, mult1 = _normalize_unit(m.group(2))
            else:
                u1, mult1 = u2, mult2
            if u1 == u2:
                q_min = max(1, round(float(m.group(1)) * mult1))
                q_max = max(q_min, round(float(m.group(3)) * mult2))
                total = round((q_min + q_max) / 2) * pack_count_hint
                summary = f"{q_min}-{q_max} {u2.value}"
                return u2, q_min, q_max, pack_count_hint, total, summary

        if m := _MULTIPACK_FRONT_RE.search(src):
            count = max(1, int(m.group(1)))
            u, mult = _normalize_unit(m.group(3))
            q = max(1, round(float(m.group(2)) * mult))
            total = count * q
            return u, q, q, count, total, f"{count} x {q} {u.value}"

        if m := _MULTIPACK_BACK_RE.search(src):
            count = max(1, int(m.group(3)))
            u, mult = _normalize_unit(m.group(2))
            q = max(1, round(float(m.group(1)) * mult))
            total = count * q
            return u, q, q, count, total, f"{count} x {q} {u.value}"

        if m := _SINGLE_UNIT_RE.search(src):
            u, mult = _normalize_unit(m.group(2))
            q = max(1, round(float(m.group(1)) * mult))
            total = q * pack_count_hint
            summary = (
                f"{pack_count_hint} x {q} {u.value}" if pack_count_hint > 1 else f"{q} {u.value}"
            )
            return u, q, q, pack_count_hint, total, summary

    if pack_count_hint > 1:
        return UnitType.pc, 1, 1, pack_count_hint, pack_count_hint, f"{pack_count_hint} pc"

    return UnitType.pc, 1, 1, 1, 1, "1 pc"


def _extract_conflict_tags(text: str) -> dict[str, str]:
    low = text.lower()
    tags: dict[str, str] = {}

    if re.search(r"\btop\s*-?\s*load\b", low):
        tags["wash_type"] = "topload"
    elif re.search(r"\bfront\s*-?\s*load\b", low):
        tags["wash_type"] = "frontload"

    if re.search(r"\b(?:sugar\s*-?\s*free|sugarfree|no\s+sugar|zero\s+sugar|diet|zero)\b", low):
        tags["sugar_variant"] = "sugarfree"
    else:
        tags["sugar_variant"] = "regular"

    if re.search(r"\bbasmati\b", low):
        tags["rice_variety"] = "basmati"
    elif re.search(r"\bsona\s*masoo?ri\b", low):
        tags["rice_variety"] = "sona_masoori"
    elif re.search(r"\bkolam\b", low):
        tags["rice_variety"] = "kolam"
    elif re.search(r"\bponni\b", low):
        tags["rice_variety"] = "ponni"
    elif re.search(r"\bbrown\s+rice\b", low):
        tags["rice_variety"] = "brown_rice"

    if re.search(r"\baloe(?:\s*vera)?\b", low):
        tags["aloe_vs_aloo"] = "aloe"
    elif re.search(r"\baloo\b|\balu\b", low):
        tags["aloe_vs_aloo"] = "aloo"

    if re.search(r"\bchicken\b", low):
        tags["diet_type"] = "chicken"
    elif re.search(r"\bmutton\b|\blamb\b", low):
        tags["diet_type"] = "mutton"
    elif re.search(r"\bfish\b|\btuna\b|\bprawn\b|\bprawns\b", low):
        tags["diet_type"] = "seafood"
    elif re.search(r"\b(?:egg|eggs)\b", low) and not re.search(r"\beggless\b", low):
        tags["diet_type"] = "egg"
    else:
        tags["diet_type"] = "veg"

    if re.search(r"\banti\s*-?\s*dandruff\b|\bantidandruff\b", low):
        tags["anti_dandruff"] = "anti_dandruff"
    else:
        tags["anti_dandruff"] = "regular"

    if re.search(r"\bchicory\b", low):
        tags["coffee_chicory"] = "chicory"
    else:
        tags["coffee_chicory"] = "pure"

    if re.search(r"\bdouble\s*-?\s*toned\b", low):
        tags["milk_variant"] = "double_toned"
    elif re.search(r"\bskim(?:med)?\b|\bslim\b", low):
        tags["milk_variant"] = "skimmed"
    elif re.search(r"\bfull\s*-?\s*cream\b|\bgold\b", low):
        tags["milk_variant"] = "full_cream"
    elif re.search(r"\btoned\b|\btaaza\b", low):
        tags["milk_variant"] = "toned"

    # Separate UHT / Tetra Pak shelf-stable milk from fresh pouch/packet milk.
    is_cooking_cream = bool(
        re.search(
            r"\b(?:fresh|cooking|whipping|heavy|low\s*-?\s*fat|dairy)\s+cream\b",
            low,
        )
    ) and not bool(re.search(r"\bfull\s*-?\s*cream\s+milk\b", low))
    is_dairy_milk = (
        bool(re.search(r"\b(?:milk|doodh)\b", low))
        and not is_cooking_cream
        and not bool(
            re.search(
                r"\b(?:dairy\s+milk|milk\s+powder|milkshake|milk\s+shake|condensed|"
                r"evaporated|chocolate|biscuit|cookie|bar|cake|soap|lotion)\b",
                low,
            )
        )
    )
    if is_cooking_cream:
        tags["dairy_form"] = "cooking_cream"
    elif is_dairy_milk:
        tags["dairy_form"] = "milk"

    if re.search(
        r"\b(?:tetra\s*paks?|tetra\s*packs?|tetrapaks?|tetra|uht|aseptic|long\s*-?\s*life)\b",
        low,
    ):
        tags["milk_packaging"] = "tetra_uht"
    elif is_dairy_milk:
        if re.search(r"\b(?:pouch|pouches|poly\s*pack|packet|sachet)\b", low):
            tags["milk_packaging"] = "fresh_pouch"
        elif re.search(r"\bhomogeni[sz]ed\s+standardi[sz]ed\b", low):
            tags["milk_packaging"] = "tetra_uht"
        else:
            tags["milk_packaging"] = "fresh_pouch"

    # Separate detergent / laundry physical forms (powder vs liquid/gel vs pod vs bar).
    if re.search(
        r"\b(?:detergent|matic|laundry|surf\s+excel|ariel|tide|rin|ujala|henko|wheel|ghadi)\b",
        low,
    ):
        if re.search(r"\b(?:liquid|gel)\b", low):
            tags["detergent_form"] = "liquid"
        elif re.search(r"\bpowder\b", low):
            tags["detergent_form"] = "powder"
        elif re.search(r"\b(?:pods?|capsules?)\b", low):
            tags["detergent_form"] = "pod"
        elif re.search(r"\bbar\b", low):
            tags["detergent_form"] = "bar"

    # Separate battery sizes (AA vs AAA vs coin/9V) and chemistry (alkaline vs lithium vs zinc).
    if re.search(r"\b(?:batter(?:y|ies)|duracell|eveready|nippo|energizer)\b", low):
        if re.search(r"\baaa\b", low):
            tags["battery_size"] = "aaa"
        elif re.search(r"\baa\b", low):
            tags["battery_size"] = "aa"
        elif re.search(r"\blr\s*44\b", low):
            tags["battery_size"] = "lr44"
        elif re.search(r"\bcr\s*2032\b", low):
            tags["battery_size"] = "cr2032"
        elif re.search(r"\b9\s*v\b", low):
            tags["battery_size"] = "9v"

        if re.search(r"\blithium\b", low):
            tags["battery_chem"] = "lithium"
        elif re.search(r"\balkaline\b", low):
            tags["battery_chem"] = "alkaline"
        elif re.search(r"\bzinc\s*-?\s*carbon\b", low):
            tags["battery_chem"] = "zinc_carbon"

    # Separate multi-item combos from single SKUs (run on promo-stripped text).
    if re.search(
        r"\bcombo\b|\d+(?:\.\d+)?\s*(?:ml|g|gm|gms|kg|l|ltr)\s*\+\s*\d+(?:\.\d+)?\s*(?:ml|g|gm|gms|kg|l|ltr)",
        low,
    ):
        tags["pack_bundle"] = "combo"
    else:
        tags["pack_bundle"] = "single"

    # Separate diaper / sanitary pad sizes when explicitly labeled.
    if re.search(
        r"\b(?:diapers?|pampers|huggies|mamy\s*poko|teddyy|sanitary\s+pads?|whisper|stayfree|sofy)\b",
        low,
    ):
        size_match = re.search(
            r"\b(?:size\s*)?(xxxl|xxl|xl|xs|nb|newborn)\b"
            r"|(?:[|(,]\s*|\bsize\s+|\bpants?\s+|\bdiapers?\s+)(s|m|l)(?:\s*[|),]|$)",
            low,
        )
        if size_match:
            raw_sz = (size_match.group(1) or size_match.group(2) or "").strip()
            tags["wearable_size"] = "nb" if raw_sz == "newborn" else raw_sz

    return tags


def _extract_brand(title_lower: str, explicit_brand: str | None) -> str:
    if explicit_brand and explicit_brand.strip():
        raw = explicit_brand.strip().lower()
        return _BRAND_ALIASES.get(raw, raw)
    for brand in _KNOWN_BRANDS:
        if re.search(rf"(?:^|\b){re.escape(brand)}(?:\b|$)", title_lower):
            return _BRAND_ALIASES.get(brand, brand)
    return ""


def _normalize_name(title_no_promo: str, brand: str) -> str:
    low = title_no_promo.lower()
    low = _RANGE_RE.sub(" ", low)
    low = _MULTIPACK_FRONT_RE.sub(" ", low)
    low = _MULTIPACK_BACK_RE.sub(" ", low)
    low = _PACK_OF_RE.sub(" ", low)
    low = _SINGLE_UNIT_RE.sub(" ", low)

    for pattern, replacement in _PHRASE_SYNONYMS:
        low = pattern.sub(replacement, low)

    low = low.replace("'s", " ")
    low = _NON_ALNUM_RE.sub(" ", low)
    tokens: list[str] = []
    brand_tokens = set(brand.split()) if brand else set()
    for tok in low.split():
        mapped = _TOKEN_SYNONYMS.get(tok, tok)
        if mapped in _STOPWORDS or mapped in brand_tokens:
            continue
        tokens.append(mapped)

    return " ".join(tokens).strip()


def parse_sku(
    raw_title: str,
    raw_pack_text: str = "",
    brand: str | None = None,
) -> ParsedSKU:
    clean_title, promo_qty_t, promo_unit_t = _strip_promos(raw_title)
    clean_pack, promo_qty_p, promo_unit_p = _strip_promos(raw_pack_text)

    promo_qty = promo_qty_p if promo_qty_p > 0 else promo_qty_t
    promo_unit = promo_unit_p if promo_unit_p is not None else promo_unit_t

    unit_type, qty_min, qty_max, pack_count, total_qty, pack_summary = _extract_quantity(
        clean_pack, clean_title
    )
    resolved_brand = _extract_brand(clean_title.lower(), brand)
    normalized_name = _normalize_name(clean_title, resolved_brand)
    conflict_tags = _extract_conflict_tags(f"{clean_title} {clean_pack}")
    is_oil = bool(_OIL_KEYWORDS_RE.search(clean_title))
    strict_count = unit_type == UnitType.pc and bool(
        re.search(
            r"\b(?:diapers?|pampers|huggies|mamy\s*poko|teddyy|sanitary\s+pads?|"
            r"whisper|stayfree|sofy|batter(?:y|ies)|duracell|eveready|nippo|energizer)\b",
            f"{clean_title} {clean_pack}",
            re.IGNORECASE,
        )
    )

    return ParsedSKU(
        brand=resolved_brand,
        normalized_name=normalized_name or clean_title.lower().strip(),
        unit_type=unit_type,
        qty_min_value=qty_min,
        qty_max_value=qty_max,
        pack_count=pack_count,
        total_normalized_qty=total_qty,
        promo_extra_qty=promo_qty,
        promo_unit_type=promo_unit,
        conflict_tags=conflict_tags,
        is_oil=is_oil,
        pack_summary=pack_summary,
        strict_count=strict_count,
    )


def _check_quantity_compatibility(
    a: ParsedSKU, b: ParsedSKU
) -> tuple[bool, Literal["exact", "pack_variance"] | None, str | None]:
    if a.unit_type == b.unit_type:
        if a.pack_count != b.pack_count:
            return False, None, "pack_count_mismatch"

        if a.qty_min_value != a.qty_max_value or b.qty_min_value != b.qty_max_value:
            overlap = max(a.qty_min_value, b.qty_min_value) <= min(a.qty_max_value, b.qty_max_value)
            if overlap:
                match_t: Literal["exact", "pack_variance"] = (
                    "exact"
                    if a.total_normalized_qty == b.total_normalized_qty
                    else "pack_variance"
                )
                return True, match_t, None

        if a.total_normalized_qty == b.total_normalized_qty:
            return True, "exact", None

        if a.strict_count or b.strict_count:
            return False, None, "quantity_mismatch"

        max_q = max(a.total_normalized_qty, b.total_normalized_qty)
        delta = abs(a.total_normalized_qty - b.total_normalized_qty) / max_q
        if delta <= 0.10:
            return True, "pack_variance", None
        return False, None, "quantity_mismatch"

    if (a.is_oil or b.is_oil) and {a.unit_type, b.unit_type} == {UnitType.ml, UnitType.g}:
        if a.pack_count != b.pack_count:
            return False, None, "pack_count_mismatch"
        ml_qty = a.total_normalized_qty if a.unit_type == UnitType.ml else b.total_normalized_qty
        g_qty = a.total_normalized_qty if a.unit_type == UnitType.g else b.total_normalized_qty
        expected_g = ml_qty * 0.91
        delta = abs(g_qty - expected_g) / max(g_qty, expected_g)
        if delta <= 0.10:
            return True, "pack_variance", None
        return False, None, "quantity_mismatch"

    return False, None, "unit_mismatch"


def _brands_compatible(brand_a: str, brand_b: str) -> bool:
    if not brand_a or not brand_b or brand_a == brand_b:
        return True
    if fuzz.ratio(brand_a, brand_b) >= 85.0:
        return True
    toks_a = re.sub(r"[^a-z0-9]+", " ", brand_a).split()
    toks_b = re.sub(r"[^a-z0-9]+", " ", brand_b).split()
    if toks_a and toks_b:
        shorter, longer = (toks_a, toks_b) if len(toks_a) <= len(toks_b) else (toks_b, toks_a)
        if longer[: len(shorter)] == shorter:
            return True
    return False


def compare_parsed_skus(
    a: ParsedSKU,
    b: ParsedSKU,
    min_name_similarity: float = 75.0,
) -> ComparisonResult:
    for axis in set(a.conflict_tags) & set(b.conflict_tags):
        if a.conflict_tags[axis] != b.conflict_tags[axis]:
            return ComparisonResult(
                compatible=False,
                match_type=None,
                rejection_reason=f"conflict:{axis}",
                similarity_score=0.0,
            )

    if not _brands_compatible(a.brand, b.brand):
        return ComparisonResult(
            compatible=False,
            match_type=None,
            rejection_reason="brand_mismatch",
            similarity_score=0.0,
        )

    qty_ok, match_type, qty_reason = _check_quantity_compatibility(a, b)
    if not qty_ok:
        return ComparisonResult(
            compatible=False,
            match_type=None,
            rejection_reason=qty_reason,
            similarity_score=0.0,
        )

    if a.brand and b.brand and a.brand == b.brand:
        score = float(
            max(
                fuzz.token_sort_ratio(a.normalized_name, b.normalized_name),
                fuzz.token_set_ratio(a.normalized_name, b.normalized_name),
            )
        )
    else:
        score = float(fuzz.token_sort_ratio(a.normalized_name, b.normalized_name))
    if score < min_name_similarity:
        return ComparisonResult(
            compatible=False,
            match_type=None,
            rejection_reason="name_mismatch",
            similarity_score=score,
        )

    return ComparisonResult(
        compatible=True,
        match_type=match_type,
        rejection_reason=None,
        similarity_score=score,
    )
