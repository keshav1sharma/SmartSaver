import Foundation

enum CatalogData {
    static let quickSearchChips: [String] = [
        "Amul Taaza 500ml",
        "Aashirvaad Atta 5kg",
        "Fortune Oil 1L",
        "Farm Eggs 6pc",
        "Tata Salt 1kg",
        "Mother Dairy Paneer 200g"
    ]

    struct SeedProduct {
        let id: String
        let displayTitle: String
        let brand: String
        let packSummary: String
        let category: String
        let unitValue: Double
        let unitKind: UnitKind
        let keywords: [String]
        let offers: [StoreOffer]
    }

    static let catalog: [SeedProduct] = [
        SeedProduct(
            id: "amul-taaza-500ml",
            displayTitle: "Amul Taaza Toned Fresh Milk",
            brand: "Amul",
            packSummary: "500 ml",
            category: "Dairy",
            unitValue: 500,
            unitKind: .milliliter,
            keywords: ["amul", "taaza", "milk", "toned", "dairy", "500ml"],
            offers: [
                StoreOffer(id: "bl-amul-500", store: .blinkit, catalogID: "bl_101", rawTitle: "Amul Taaza Toned Fresh Milk", rawPackText: "500 ml", brand: "Amul", pricePaise: 2800, mrpPaise: 2800, unitValue: 500, unitKind: .milliliter, inStock: true, matchType: .exact, etaMinutes: 9),
                StoreOffer(id: "zp-amul-500", store: .zepto, catalogID: "zp_101", rawTitle: "Amul Taaza Toned Milk Pouch", rawPackText: "500 ml", brand: "Amul", pricePaise: 2700, mrpPaise: 2800, unitValue: 500, unitKind: .milliliter, inStock: true, matchType: .exact, etaMinutes: 10),
                StoreOffer(id: "im-amul-500", store: .instamart, catalogID: "im_101", rawTitle: "Amul Taaza Fresh Toned Milk", rawPackText: "500 ml", brand: "Amul", pricePaise: 2800, mrpPaise: 2800, unitValue: 500, unitKind: .milliliter, inStock: true, matchType: .exact, etaMinutes: 12),
                StoreOffer(id: "bb-amul-500", store: .bbnow, catalogID: "bb_101", rawTitle: "Amul Taaza Toned Milk", rawPackText: "500 ml", brand: "Amul", pricePaise: 2750, mrpPaise: 2800, unitValue: 500, unitKind: .milliliter, inStock: true, matchType: .exact, etaMinutes: 15)
            ]
        ),
        SeedProduct(
            id: "aashirvaad-atta-5kg",
            displayTitle: "Aashirvaad Shudh Chakki Atta",
            brand: "Aashirvaad",
            packSummary: "5 kg",
            category: "Staples",
            unitValue: 5000,
            unitKind: .gram,
            keywords: ["aashirvaad", "atta", "wheat", "flour", "chakki", "5kg"],
            offers: [
                StoreOffer(id: "bl-atta-5", store: .blinkit, catalogID: "bl_201", rawTitle: "Aashirvaad Shudh Chakki Atta", rawPackText: "5 kg", brand: "Aashirvaad", pricePaise: 24900, mrpPaise: 28500, unitValue: 5000, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 11),
                StoreOffer(id: "zp-atta-5", store: .zepto, catalogID: "zp_201", rawTitle: "Aashirvaad Whole Wheat Atta", rawPackText: "5 kg", brand: "Aashirvaad", pricePaise: 23900, mrpPaise: 28500, unitValue: 5000, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 10),
                StoreOffer(id: "im-atta-5", store: .instamart, catalogID: "im_201", rawTitle: "Aashirvaad Shudh Chakki Atta Bag", rawPackText: "5 kg", brand: "Aashirvaad", pricePaise: 25500, mrpPaise: 28500, unitValue: 5000, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 13),
                StoreOffer(id: "bb-atta-5", store: .bbnow, catalogID: "bb_201", rawTitle: "Aashirvaad Atta - Whole Wheat", rawPackText: "5 kg", brand: "Aashirvaad", pricePaise: 23200, mrpPaise: 28500, unitValue: 5000, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 16)
            ]
        ),
        SeedProduct(
            id: "fortune-oil-1l",
            displayTitle: "Fortune Sunlite Refined Sunflower Oil",
            brand: "Fortune",
            packSummary: "1 L / 910 g",
            category: "Oil & Ghee",
            unitValue: 1000,
            unitKind: .milliliter,
            keywords: ["fortune", "oil", "sunflower", "sunlite", "refined", "1l", "910g"],
            offers: [
                StoreOffer(id: "bl-oil-1l", store: .blinkit, catalogID: "bl_301", rawTitle: "Fortune Sunlite Refined Sunflower Oil", rawPackText: "1 L", brand: "Fortune", pricePaise: 14900, mrpPaise: 17500, unitValue: 1000, unitKind: .milliliter, inStock: true, matchType: .exact, etaMinutes: 10),
                StoreOffer(id: "zp-oil-910", store: .zepto, catalogID: "zp_301", rawTitle: "Fortune Sunlite Sunflower Oil Pouch", rawPackText: "910 g", brand: "Fortune", pricePaise: 13800, mrpPaise: 17500, unitValue: 910, unitKind: .gram, inStock: true, matchType: .packVariance, etaMinutes: 11),
                StoreOffer(id: "im-oil-1l", store: .instamart, catalogID: "im_301", rawTitle: "Fortune Sunlite Refined Oil Pouch", rawPackText: "1 L", brand: "Fortune", pricePaise: 15200, mrpPaise: 17500, unitValue: 1000, unitKind: .milliliter, inStock: true, matchType: .exact, etaMinutes: 12),
                StoreOffer(id: "bb-oil-910", store: .bbnow, catalogID: "bb_301", rawTitle: "Fortune Sunflower Oil", rawPackText: "910 g", brand: "Fortune", pricePaise: 13500, mrpPaise: 17500, unitValue: 910, unitKind: .gram, inStock: true, matchType: .packVariance, etaMinutes: 15)
            ]
        ),
        SeedProduct(
            id: "farm-eggs-6pc",
            displayTitle: "Farm Fresh White Eggs",
            brand: "Farm Fresh",
            packSummary: "6 pc",
            category: "Eggs",
            unitValue: 6,
            unitKind: .piece,
            keywords: ["farm", "fresh", "white", "eggs", "egg", "6pc", "6 pcs"],
            offers: [
                StoreOffer(id: "bl-egg-6", store: .blinkit, catalogID: "bl_401", rawTitle: "Farm Fresh White Eggs", rawPackText: "6 pcs", brand: "Farm Fresh", pricePaise: 5400, mrpPaise: 6200, unitValue: 6, unitKind: .piece, inStock: true, matchType: .exact, etaMinutes: 9),
                StoreOffer(id: "zp-egg-6", store: .zepto, catalogID: "zp_401", rawTitle: "White Farm Eggs Tray", rawPackText: "6 pcs", brand: "Farm Fresh", pricePaise: 4900, mrpPaise: 6200, unitValue: 6, unitKind: .piece, inStock: true, matchType: .exact, etaMinutes: 10),
                StoreOffer(id: "im-egg-6", store: .instamart, catalogID: "im_401", rawTitle: "Farm Eggs White", rawPackText: "6 pcs", brand: "Farm Fresh", pricePaise: 5200, mrpPaise: 6200, unitValue: 6, unitKind: .piece, inStock: false, matchType: .exact, etaMinutes: 12),
                StoreOffer(id: "bb-egg-6", store: .bbnow, catalogID: "bb_401", rawTitle: "Farm Fresh Eggs Regular", rawPackText: "6 pcs", brand: "Farm Fresh", pricePaise: 4600, mrpPaise: 6000, unitValue: 6, unitKind: .piece, inStock: true, matchType: .exact, etaMinutes: 14)
            ]
        ),
        SeedProduct(
            id: "tata-salt-1kg",
            displayTitle: "Tata Salt Vacuum Evaporated Iodised",
            brand: "Tata",
            packSummary: "1 kg",
            category: "Staples",
            unitValue: 1000,
            unitKind: .gram,
            keywords: ["tata", "salt", "iodised", "1kg"],
            offers: [
                StoreOffer(id: "bl-salt-1", store: .blinkit, catalogID: "bl_501", rawTitle: "Tata Salt Iodised", rawPackText: "1 kg", brand: "Tata", pricePaise: 2800, mrpPaise: 3000, unitValue: 1000, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 9),
                StoreOffer(id: "zp-salt-1", store: .zepto, catalogID: "zp_501", rawTitle: "Tata Vacuum Evaporated Salt", rawPackText: "1 kg", brand: "Tata", pricePaise: 2700, mrpPaise: 3000, unitValue: 1000, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 10),
                StoreOffer(id: "im-salt-1", store: .instamart, catalogID: "im_501", rawTitle: "Tata Salt Iodised Pouch", rawPackText: "1 kg", brand: "Tata", pricePaise: 2800, mrpPaise: 3000, unitValue: 1000, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 12),
                StoreOffer(id: "bb-salt-1", store: .bbnow, catalogID: "bb_501", rawTitle: "Tata Salt", rawPackText: "1 kg", brand: "Tata", pricePaise: 2600, mrpPaise: 3000, unitValue: 1000, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 15)
            ]
        ),
        SeedProduct(
            id: "mother-dairy-paneer-200g",
            displayTitle: "Mother Dairy Classic Fresh Paneer",
            brand: "Mother Dairy",
            packSummary: "200 g",
            category: "Dairy",
            unitValue: 200,
            unitKind: .gram,
            keywords: ["mother", "dairy", "paneer", "fresh", "classic", "200g"],
            offers: [
                StoreOffer(id: "bl-pan-200", store: .blinkit, catalogID: "bl_601", rawTitle: "Mother Dairy Classic Paneer", rawPackText: "200 g", brand: "Mother Dairy", pricePaise: 9500, mrpPaise: 9800, unitValue: 200, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 10),
                StoreOffer(id: "zp-pan-200", store: .zepto, catalogID: "zp_601", rawTitle: "Mother Dairy Fresh Paneer Block", rawPackText: "200 g", brand: "Mother Dairy", pricePaise: 8900, mrpPaise: 9800, unitValue: 200, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 9),
                StoreOffer(id: "im-pan-200", store: .instamart, catalogID: "im_601", rawTitle: "Mother Dairy Paneer Pouch", rawPackText: "200 g", brand: "Mother Dairy", pricePaise: 9400, mrpPaise: 9800, unitValue: 200, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 12),
                StoreOffer(id: "bb-pan-200", store: .bbnow, catalogID: "bb_601", rawTitle: "Mother Dairy Malai Paneer", rawPackText: "200 g", brand: "Mother Dairy", pricePaise: 9100, mrpPaise: 9800, unitValue: 200, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 15)
            ]
        ),
        SeedProduct(
            id: "maggi-noodles-280g",
            displayTitle: "MAGGI 2-Minute Masala Noodles",
            brand: "MAGGI",
            packSummary: "280 g",
            category: "Snacks",
            unitValue: 280,
            unitKind: .gram,
            keywords: ["maggi", "noodles", "masala", "instant", "280g"],
            offers: [
                StoreOffer(id: "bl-mag-280", store: .blinkit, catalogID: "bl_701", rawTitle: "MAGGI 2-Minute Masala Noodles", rawPackText: "280 g", brand: "MAGGI", pricePaise: 5600, mrpPaise: 6000, unitValue: 280, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 9),
                StoreOffer(id: "zp-mag-280", store: .zepto, catalogID: "zp_701", rawTitle: "Maggi Masala Noodles 4-Pack", rawPackText: "280 g", brand: "MAGGI", pricePaise: 5400, mrpPaise: 6000, unitValue: 280, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 10),
                StoreOffer(id: "im-mag-280", store: .instamart, catalogID: "im_701", rawTitle: "MAGGI Masala Instant Noodles", rawPackText: "280 g", brand: "MAGGI", pricePaise: 5800, mrpPaise: 6000, unitValue: 280, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 13),
                StoreOffer(id: "bb-mag-280", store: .bbnow, catalogID: "bb_701", rawTitle: "Maggi 2-Min Masala Noodles", rawPackText: "280 g", brand: "MAGGI", pricePaise: 5500, mrpPaise: 6000, unitValue: 280, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 15)
            ]
        ),
        SeedProduct(
            id: "amul-butter-100g",
            displayTitle: "Amul Pasteurised Butter",
            brand: "Amul",
            packSummary: "100 g",
            category: "Dairy",
            unitValue: 100,
            unitKind: .gram,
            keywords: ["amul", "butter", "salted", "dairy", "100g"],
            offers: [
                StoreOffer(id: "bl-but-100", store: .blinkit, catalogID: "bl_801", rawTitle: "Amul Pasteurised Butter", rawPackText: "100 g", brand: "Amul", pricePaise: 6000, mrpPaise: 6000, unitValue: 100, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 9),
                StoreOffer(id: "zp-but-100", store: .zepto, catalogID: "zp_801", rawTitle: "Amul Salted Butter", rawPackText: "100 g", brand: "Amul", pricePaise: 5800, mrpPaise: 6000, unitValue: 100, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 10),
                StoreOffer(id: "im-but-100", store: .instamart, catalogID: "im_801", rawTitle: "Amul Pasteurised Salted Butter", rawPackText: "100 g", brand: "Amul", pricePaise: 6000, mrpPaise: 6000, unitValue: 100, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 12),
                StoreOffer(id: "bb-but-100", store: .bbnow, catalogID: "bb_801", rawTitle: "Amul Butter - Pasteurised", rawPackText: "100 g", brand: "Amul", pricePaise: 5700, mrpPaise: 6000, unitValue: 100, unitKind: .gram, inStock: true, matchType: .exact, etaMinutes: 15)
            ]
        )
    ]
}
