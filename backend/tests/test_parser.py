from app.db.models import UnitType
from app.matching.parser import compare_parsed_skus, parse_sku


def test_unit_conversions_and_promotional_suffixes() -> None:
    p1 = parse_sku("Tata Salt Iodised Salt", "1 kg")
    assert p1.unit_type == UnitType.g
    assert p1.total_normalized_qty == 1000
    assert p1.promo_extra_qty == 0

    p2 = parse_sku("Tata Salt 1 kg + 100g Free")
    assert p2.unit_type == UnitType.g
    assert p2.total_normalized_qty == 1000
    assert p2.promo_extra_qty == 100
    assert p2.promo_unit_type == UnitType.g

    p3 = parse_sku("Tropicana Orange Juice", "1 litre")
    p4 = parse_sku("Tropicana Orange Juice", "1000 ml")
    assert p3.unit_type == UnitType.ml
    assert p3.total_normalized_qty == 1000
    assert compare_parsed_skus(p3, p4).match_type == "exact"

    p5 = parse_sku("Coriander Leaves", "1 bunch")
    assert p5.unit_type == UnitType.bunch
    assert p5.total_normalized_qty == 1


def test_multipacks_and_variable_weight_ranges() -> None:
    m1 = parse_sku("Amul Taaza Toned Milk", "2 x 500 ml")
    m2 = parse_sku("Amul Taaza Toned Milk", "500 ml (Pack of 2)")
    assert m1.pack_count == 2
    assert m1.total_normalized_qty == 1000
    assert m2.pack_count == 2
    assert m2.total_normalized_qty == 1000
    assert compare_parsed_skus(m1, m2).match_type == "exact"

    r1 = parse_sku("Fresh Onion", "450g-550g")
    r2 = parse_sku("Fresh Onion", "450 - 550 g")
    exact_mid = parse_sku("Fresh Onion", "500 g")
    assert r1.qty_min_value == 450
    assert r1.qty_max_value == 550
    assert r2.qty_min_value == 450
    assert r2.qty_max_value == 550
    assert compare_parsed_skus(r1, exact_mid).compatible is True


def test_shrinkflation_oil_density_and_strict_rejection() -> None:
    s1 = parse_sku("Lays Classic Salted Chips", "48 g")
    s2 = parse_sku("Lays Classic Salted Chips", "52 g")
    res_shrink = compare_parsed_skus(s1, s2)
    assert res_shrink.compatible is True
    assert res_shrink.match_type == "pack_variance"

    o1 = parse_sku("Fortune Sunlite Refined Sunflower Oil", "1 L")
    o2 = parse_sku("Fortune Sunlite Refined Sunflower Oil", "910 g")
    res_oil = compare_parsed_skus(o1, o2)
    assert res_oil.compatible is True
    assert res_oil.match_type == "pack_variance"

    half = parse_sku("Amul Taaza Toned Milk", "500 ml")
    full = parse_sku("Amul Taaza Toned Milk", "1 L")
    res_reject = compare_parsed_skus(half, full)
    assert res_reject.compatible is False
    assert res_reject.rejection_reason == "quantity_mismatch"


def test_hindi_english_synonyms() -> None:
    synonym_pairs = [
        ("Amul Masti Dahi 400 g", "Amul Masti Curd 400 g"),
        ("Aashirvaad Atta 5 kg", "Aashirvaad Whole Wheat Flour 5 kg"),
        ("Fortune Besan 500 g", "Fortune Gram Flour 500 g"),
        ("Everest Jeera 100 g", "Everest Cumin 100 g"),
        ("Everest Haldi 200 g", "Everest Turmeric 200 g"),
        ("Amul Paneer 200 g", "Amul Cottage Cheese 200 g"),
        ("Fortune Poha 500 g", "Fortune Flattened Rice 500 g"),
        ("BB Royal Suji 500 g", "BB Royal Semolina 500 g"),
        ("Fortune Rava 500 g", "Fortune Semolina 500 g"),
    ]
    for title_a, title_b in synonym_pairs:
        res = compare_parsed_skus(parse_sku(title_a), parse_sku(title_b))
        assert res.compatible is True, f"Expected synonym match for {title_a!r} vs {title_b!r}"


def test_exclusive_identity_conflict_matrix() -> None:
    conflict_pairs = [
        ("Surf Excel Matic Top Load 2 kg", "Surf Excel Matic Front Load 2 kg"),
        ("Coca Cola 750 ml", "Coca Cola Zero 750 ml"),
        ("Sprite 500 ml", "Sprite Sugar Free 500 ml"),
        ("India Gate Basmati Rice 5 kg", "India Gate Sona Masoori Rice 5 kg"),
        ("India Gate Basmati Rice 5 kg", "India Gate Kolam Rice 5 kg"),
        ("Patanjali Aloe Vera 200 g", "Patanjali Aloo Bhujia 200 g"),
        ("Maggi Chicken Noodles 70 g", "Maggi Veg Noodles 70 g"),
        ("Veeba Egg Mayonnaise 250 g", "Veeba Veg Mayonnaise 250 g"),
        ("Knorr Mutton Soup 50 g", "Knorr Veg Soup 50 g"),
        ("Head & Shoulders Anti-Dandruff 340 ml", "Head & Shoulders Smooth & Silky 340 ml"),
        ("Bru Instant Coffee Chicory 100 g", "Bru Pure Coffee 100 g"),
        ("Amul Gold Full Cream Milk 500 ml", "Amul Taaza Toned Milk 500 ml"),
        ("Amul Taaza Toned Milk 500 ml", "Amul Double Toned Milk 500 ml"),
        ("Mother Dairy Full Cream Milk 1 L", "Mother Dairy Skimmed Milk 1 L"),
        ("Amul Gold Milk 1 Ltr", "Amul Gold Homogenised Standardised Milk, 1 L Tetra Pak"),
        ("Amul Gold Full Cream Milk 1 L", "Amul Gold Homogenised Standardised Milk 1 L"),
        ("Amul Taaza Toned Milk 1 L", "Amul Taaza UHT Milk 1 L"),
    ]
    for title_a, title_b in conflict_pairs:
        res = compare_parsed_skus(parse_sku(title_a), parse_sku(title_b))
        assert res.compatible is False, (
            f"Expected conflict rejection for {title_a!r} vs {title_b!r}"
        )
        assert res.rejection_reason is not None and res.rejection_reason.startswith("conflict:")

    # Two Tetra Pak listings of the same milk should still match.
    tetra_match = compare_parsed_skus(
        parse_sku("Amul Taaza Toned Milk", "1 L Tetra Pak"),
        parse_sku("Amul Taaza Toned UHT Milk", "1 L"),
    )
    assert tetra_match.compatible is True

    # Non-milk products mentioning "dairy milk" must not pick up milk packaging conflicts.
    choc_match = compare_parsed_skus(
        parse_sku("Cadbury Dairy Milk 50 g"),
        parse_sku("Cadbury Dairy Milk Chocolate 50 g"),
    )
    assert choc_match.compatible is True


def test_real_world_hardened_conflict_guards_and_sub_brands() -> None:
    # Detergent physical form: powder vs liquid/gel
    detergent_res = compare_parsed_skus(
        parse_sku("Ariel Top Load Detergent Powder", "2 kg", "Ariel"),
        parse_sku("Ariel Power Gel Liquid Detergent Top Load", "2 kg", "Ariel"),
    )
    assert detergent_res.compatible is False
    assert detergent_res.rejection_reason == "conflict:detergent_form"

    # Battery size (AA vs AAA) and chemistry (Lithium vs Alkaline)
    aa_vs_aaa = compare_parsed_skus(
        parse_sku("Nippo Thor Digi AA Alkaline Battery", "4 pcs", "Nippo"),
        parse_sku("Nippo Alkaline Thor AAA Battery 1.5 Volts", "4 units", "Nippo"),
    )
    assert aa_vs_aaa.compatible is False
    assert aa_vs_aaa.rejection_reason == "conflict:battery_size"

    lithium_vs_alk = compare_parsed_skus(
        parse_sku("Eveready Ultima Lithium AAA Battery", "2 pcs", "Eveready"),
        parse_sku("Eveready Ultima Alkaline AAA Battery", "2 pieces", "Eveready"),
    )
    assert lithium_vs_alk.compatible is False
    assert lithium_vs_alk.rejection_reason == "conflict:battery_chem"

    # Multi-item combo vs single SKU (promo suffixes like "+ 100g Free" must still match)
    combo_res = compare_parsed_skus(
        parse_sku("Fortune Sugar", "1 kg", "Fortune"),
        parse_sku("Fortune Sugar 1 kg + Tata Sampann Iodized Salt 1 kg", "1 Combo", "Fortune"),
    )
    assert combo_res.compatible is False
    assert combo_res.rejection_reason == "conflict:pack_bundle"

    redbull_combo = compare_parsed_skus(
        parse_sku("Red Bull Energy Drink Sugar Free", "250 ml", "Red Bull"),
        parse_sku("Red Bull Drink (250 ml) + Drink (Sugar Free) - 250 ml", "250 ml + 250 ml"),
    )
    assert redbull_combo.compatible is False
    assert redbull_combo.rejection_reason == "conflict:pack_bundle"

    # Fresh cooking cream vs full-cream milk
    cream_vs_milk = compare_parsed_skus(
        parse_sku("Amul Gold Homogenised Standardised Full Cream Milk", "1 ltr", "Amul"),
        parse_sku("Amul Fresh Cream", "1 L Carton", "Amul"),
    )
    assert cream_vs_milk.compatible is False
    assert cream_vs_milk.rejection_reason == "conflict:dairy_form"

    # Diaper exact count and explicit size guards (no +/-10% shrinkflation on count)
    diaper_count = compare_parsed_skus(
        parse_sku("Huggies Natural Soft Premium Baby Diaper", "70 pcs", "Huggies"),
        parse_sku("Huggies Natural Soft Premium Baby Diaper", "76 Pieces", "Huggies"),
    )
    assert diaper_count.compatible is False
    assert diaper_count.rejection_reason == "quantity_mismatch"

    diaper_size = compare_parsed_skus(
        parse_sku("Teddyy Baby Pant Style Diaper | L | 62 pcs", "62 pcs", "Teddyy"),
        parse_sku("Teddyy Easy Pant Diaper (M, 7-12 Kg, 62 Pieces)", "62 Pieces", "Teddyy"),
    )
    assert diaper_size.compatible is False
    assert diaper_size.rejection_reason == "conflict:wearable_size"

    # Sub-brand prefix compatibility recovers real cross-store brand formatting differences
    sub_brand_matches = [
        (
            parse_sku("Nivea Men Active Clean Shower Gel", "500 ml", "Nivea"),
            parse_sku("Nivea Men Active Clean 3 in 1 Shower Gel", "500 ml", "Nivea Men"),
        ),
        (
            parse_sku("Parle-G Original Gluco Biscuit", "800 g", "Parle-G"),
            parse_sku("Parle Original Gluco Biscuits", "800 g Pouch", "Parle"),
        ),
        (
            parse_sku("24 Mantra Organic Whole Wheat Atta", "5 kg", "24 Mantra"),
            parse_sku("24 Mantra Organic Whole Wheat Atta", "5 kg Pouch", "24 Mantra Organic"),
        ),
        (
            parse_sku("Cadbury Fuse Chocolate Bar", "23 g", "Cadbury Fuse"),
            parse_sku("Cadbury Fuse Chocolate Bar", "23 g", "Cadbury"),
        ),
    ]
    for a, b in sub_brand_matches:
        res = compare_parsed_skus(a, b)
        assert res.compatible is True, f"Expected sub-brand match for {a} vs {b}: {res}"

    # Distinct brands remain blocked
    distinct_brand = compare_parsed_skus(
        parse_sku("Mother Dairy Processed Cheese Block", "200 g", "Mother Dairy"),
        parse_sku("Amul Processed Cheese Block", "200 g", "Amul"),
    )
    assert distinct_brand.compatible is False
    assert distinct_brand.rejection_reason == "brand_mismatch"
