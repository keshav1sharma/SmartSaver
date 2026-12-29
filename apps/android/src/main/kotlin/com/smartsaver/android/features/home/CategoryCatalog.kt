package com.smartsaver.android.features.home

import androidx.annotation.DrawableRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BakeryDining
import androidx.compose.material.icons.rounded.BreakfastDining
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Egg
import androidx.compose.material.icons.rounded.EmojiFoodBeverage
import androidx.compose.material.icons.rounded.Fastfood
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Icecream
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.LocalBar
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.LocalPizza
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material.icons.rounded.RamenDining
import androidx.compose.material.icons.rounded.RiceBowl
import androidx.compose.material.icons.rounded.SetMeal
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.smartsaver.android.R

data class CategorySubItem(
    val id: String,
    val label: String,
    val query: String,
    val icon: ImageVector,
    val lightBg: Color,
    val darkBg: Color,
    val iconTintLight: Color,
    val iconTintDark: Color,
)

data class BrowseCategory(
    val id: String,
    val title: String,
    val aisle: String,
    val savingsTag: String,
    @DrawableRes val imageRes: Int,
    val subcategories: List<CategorySubItem>,
)

object CategoryCatalog {
    val all: List<BrowseCategory> = listOf(
        BrowseCategory(
            id = "produce",
            title = "Vegetables & Fruits",
            aisle = "Grocery & Kitchen",
            savingsTag = "Save 24%",
            imageRes = R.drawable.cat_produce,
            subcategories = listOf(
                CategorySubItem("all", "All", "fresh vegetables", Icons.Rounded.GridView, Color(0xFFE7F9EE), Color(0xFF143524), Color(0xFF15803D), Color(0xFF4ADE80)),
                CategorySubItem("veggies", "Fresh Veggies", "tomato onion potato", Icons.Rounded.Eco, Color(0xFFE8F8EC), Color(0xFF153622), Color(0xFF15803D), Color(0xFF4ADE80)),
                CategorySubItem("fruits", "Fresh Fruits", "banana apple", Icons.Rounded.LocalFlorist, Color(0xFFFFF3E0), Color(0xFF3A270C), Color(0xFFD97706), Color(0xFFFBBF24)),
                CategorySubItem("herbs", "Coriander & Herbs", "coriander ginger garlic", Icons.Rounded.Spa, Color(0xFFE0F7F4), Color(0xFF0E342F), Color(0xFF0F766E), Color(0xFF5EEAD4)),
                CategorySubItem("exotics", "Exotics", "capsicum broccoli", Icons.Rounded.AutoAwesome, Color(0xFFF3E8FF), Color(0xFF2D1B44), Color(0xFF7C3AED), Color(0xFFC4B5FD)),
                CategorySubItem("roots", "Roots & Greens", "carrot spinach", Icons.Rounded.Grass, Color(0xFFFFEDE6), Color(0xFF3B1E12), Color(0xFFEA580C), Color(0xFFFB923C)),
            ),
        ),
        BrowseCategory(
            id = "dairy",
            title = "Dairy, Bread & Eggs",
            aisle = "Grocery & Kitchen",
            savingsTag = "Save 18%",
            imageRes = R.drawable.cat_dairy,
            subcategories = listOf(
                CategorySubItem("all", "All", "milk", Icons.Rounded.GridView, Color(0xFFE6F4FE), Color(0xFF0F2D42), Color(0xFF0369A1), Color(0xFF7DD3FC)),
                CategorySubItem("milk", "Milk", "amul milk", Icons.Rounded.LocalDrink, Color(0xFFE0F2FE), Color(0xFF0E2F44), Color(0xFF0284C7), Color(0xFF38BDF8)),
                CategorySubItem("paneer", "Paneer & Curd", "paneer curd", Icons.Rounded.Kitchen, Color(0xFFE9FBF2), Color(0xFF103526), Color(0xFF047857), Color(0xFF5EEAD4)),
                CategorySubItem("eggs", "Eggs", "eggs", Icons.Rounded.Egg, Color(0xFFFEF3C7), Color(0xFF3A290B), Color(0xFFB45309), Color(0xFFFCD34D)),
                CategorySubItem("butter", "Butter & Cheese", "amul butter cheese", Icons.Rounded.BreakfastDining, Color(0xFFFFF7D6), Color(0xFF3B300A), Color(0xFFCA8A04), Color(0xFFFDE047)),
                CategorySubItem("bread", "Bread & Pav", "brown bread", Icons.Rounded.BakeryDining, Color(0xFFFFEFE6), Color(0xFF3A2013), Color(0xFFC2410C), Color(0xFFFB923C)),
            ),
        ),
        BrowseCategory(
            id = "staples",
            title = "Atta, Rice & Dal",
            aisle = "Grocery & Kitchen",
            savingsTag = "Save 22%",
            imageRes = R.drawable.cat_staples,
            subcategories = listOf(
                CategorySubItem("all", "All", "atta", Icons.Rounded.GridView, Color(0xFFFEF6E4), Color(0xFF3A2A0E), Color(0xFFB45309), Color(0xFFFBBF24)),
                CategorySubItem("atta", "Atta & Flour", "aashirvaad atta", Icons.Rounded.Grain, Color(0xFFFEF3C7), Color(0xFF3B2B0C), Color(0xFFB45309), Color(0xFFFCD34D)),
                CategorySubItem("rice", "Basmati Rice", "basmati rice", Icons.Rounded.RiceBowl, Color(0xFFE9FBF2), Color(0xFF113525), Color(0xFF047857), Color(0xFF5EEAD4)),
                CategorySubItem("dal", "Dal & Pulses", "toor dal", Icons.Rounded.SetMeal, Color(0xFFFFEDE6), Color(0xFF3C1F12), Color(0xFFC2410C), Color(0xFFFB923C)),
                CategorySubItem("poha", "Poha & Sooji", "poha sooji", Icons.Rounded.BreakfastDining, Color(0xFFF3EBFF), Color(0xFF2B1C42), Color(0xFF6D28D9), Color(0xFFC4B5FD)),
            ),
        ),
        BrowseCategory(
            id = "oil_masala",
            title = "Oil, Ghee & Masala",
            aisle = "Grocery & Kitchen",
            savingsTag = "Save 16%",
            imageRes = R.drawable.cat_oil_masala,
            subcategories = listOf(
                CategorySubItem("all", "All", "oil", Icons.Rounded.GridView, Color(0xFFFFF1E6), Color(0xFF3C2012), Color(0xFFC2410C), Color(0xFFFB923C)),
                CategorySubItem("oil", "Cooking Oil", "sunflower oil", Icons.Rounded.WaterDrop, Color(0xFFFEF3C7), Color(0xFF3A290A), Color(0xFFD97706), Color(0xFFFBBF24)),
                CategorySubItem("ghee", "Pure Ghee", "cow ghee", Icons.Rounded.AutoAwesome, Color(0xFFFFF7D6), Color(0xFF3B300A), Color(0xFFCA8A04), Color(0xFFFDE047)),
                CategorySubItem("spices", "Spices & Masala", "turmeric chilli masala", Icons.Rounded.LocalFireDepartment, Color(0xFFFFE8E6), Color(0xFF3E1616), Color(0xFFDC2626), Color(0xFFF87171)),
                CategorySubItem("salt", "Salt & Sugar", "tata salt", Icons.Rounded.Grain, Color(0xFFE0F2FE), Color(0xFF0E2F44), Color(0xFF0369A1), Color(0xFF7DD3FC)),
            ),
        ),
        BrowseCategory(
            id = "snacks",
            title = "Munchies & Snacks",
            aisle = "Snacks, Bakery & Drinks",
            savingsTag = "Save 20%",
            imageRes = R.drawable.cat_snacks,
            subcategories = listOf(
                CategorySubItem("all", "All", "chips", Icons.Rounded.GridView, Color(0xFFF3EBFF), Color(0xFF2B1C42), Color(0xFF6D28D9), Color(0xFFC4B5FD)),
                CategorySubItem("chips", "Chips & Crisps", "lays chips", Icons.Rounded.Fastfood, Color(0xFFFFF3E0), Color(0xFF3A260C), Color(0xFFD97706), Color(0xFFFBBF24)),
                CategorySubItem("namkeen", "Namkeen & Bhujia", "bhujia namkeen", Icons.Rounded.LocalFireDepartment, Color(0xFFFFECE6), Color(0xFF3D1D14), Color(0xFFEA580C), Color(0xFFFB923C)),
                CategorySubItem("noodles", "Instant Noodles", "maggi noodles", Icons.Rounded.RamenDining, Color(0xFFFEF3C7), Color(0xFF3B2B0B), Color(0xFFB45309), Color(0xFFFCD34D)),
                CategorySubItem("popcorn", "Popcorn & Dips", "popcorn nachos", Icons.Rounded.LocalPizza, Color(0xFFE9FBF2), Color(0xFF103525), Color(0xFF047857), Color(0xFF5EEAD4)),
            ),
        ),
        BrowseCategory(
            id = "beverages",
            title = "Cold Drinks & Tea",
            aisle = "Snacks, Bakery & Drinks",
            savingsTag = "Save 15%",
            imageRes = R.drawable.cat_beverages,
            subcategories = listOf(
                CategorySubItem("all", "All", "tea", Icons.Rounded.GridView, Color(0xFFE6FAF5), Color(0xFF0E342E), Color(0xFF0F766E), Color(0xFF5EEAD4)),
                CategorySubItem("tea", "Tea & Chai", "red label tea", Icons.Rounded.EmojiFoodBeverage, Color(0xFFE8F8EC), Color(0xFF123624), Color(0xFF15803D), Color(0xFF4ADE80)),
                CategorySubItem("coffee", "Coffee", "nescafe coffee", Icons.Rounded.Coffee, Color(0xFFFFEFE6), Color(0xFF382115), Color(0xFF9A3412), Color(0xFFFDBA74)),
                CategorySubItem("juices", "Fruit Juices", "mango juice", Icons.Rounded.LocalBar, Color(0xFFFEF3C7), Color(0xFF3A280A), Color(0xFFD97706), Color(0xFFFBBF24)),
                CategorySubItem("colas", "Soft Drinks", "coca cola", Icons.Rounded.LocalDrink, Color(0xFFE0F2FE), Color(0xFF0D2E45), Color(0xFF0284C7), Color(0xFF38BDF8)),
            ),
        ),
        BrowseCategory(
            id = "dry_fruits",
            title = "Dry Fruits & Cereals",
            aisle = "Grocery & Kitchen",
            savingsTag = "Save 25%",
            imageRes = R.drawable.cat_dry_fruits,
            subcategories = listOf(
                CategorySubItem("all", "All", "almonds", Icons.Rounded.GridView, Color(0xFFFAF3E3), Color(0xFF392B11), Color(0xFFB45309), Color(0xFFFCD34D)),
                CategorySubItem("nuts", "Almonds & Cashews", "almonds cashews", Icons.Rounded.Spa, Color(0xFFFFF1E6), Color(0xFF3A2013), Color(0xFFC2410C), Color(0xFFFB923C)),
                CategorySubItem("cereals", "Breakfast Cereals", "cornflakes muesli", Icons.Rounded.BreakfastDining, Color(0xFFFEF3C7), Color(0xFF3A290B), Color(0xFFD97706), Color(0xFFFBBF24)),
                CategorySubItem("oats", "Oats", "quaker oats", Icons.Rounded.RiceBowl, Color(0xFFE9FBF2), Color(0xFF103525), Color(0xFF047857), Color(0xFF5EEAD4)),
                CategorySubItem("seeds", "Chia & Seeds", "chia seeds", Icons.Rounded.Eco, Color(0xFFE6F4FE), Color(0xFF0E2F44), Color(0xFF0369A1), Color(0xFF7DD3FC)),
            ),
        ),
        BrowseCategory(
            id = "bakery",
            title = "Bakery & Biscuits",
            aisle = "Snacks, Bakery & Drinks",
            savingsTag = "Save 19%",
            imageRes = R.drawable.cat_bakery,
            subcategories = listOf(
                CategorySubItem("all", "All", "biscuits", Icons.Rounded.GridView, Color(0xFFFFEFEA), Color(0xFF3A1F18), Color(0xFFC2410C), Color(0xFFFB923C)),
                CategorySubItem("biscuits", "Biscuits", "digestive biscuits", Icons.Rounded.Cookie, Color(0xFFFEF3C7), Color(0xFF3A280A), Color(0xFFB45309), Color(0xFFFCD34D)),
                CategorySubItem("cookies", "Cookies", "choco chip cookies", Icons.Rounded.Icecream, Color(0xFFF3EBFF), Color(0xFF2B1C42), Color(0xFF6D28D9), Color(0xFFC4B5FD)),
                CategorySubItem("rusks", "Rusks & Cakes", "toast rusk", Icons.Rounded.Cake, Color(0xFFFFE8EE), Color(0xFF3D1724), Color(0xFFBE185D), Color(0xFFF472B6)),
                CategorySubItem("buns", "Buns & Croissants", "croissant", Icons.Rounded.LunchDining, Color(0xFFE9FBF2), Color(0xFF103525), Color(0xFF047857), Color(0xFF5EEAD4)),
            ),
        ),
    )

    val homePrimarySix: List<BrowseCategory> = all.take(6)

    val byAisle: Map<String, List<BrowseCategory>> = all.groupBy { it.aisle }

    fun findById(id: String): BrowseCategory = all.firstOrNull { it.id == id } ?: all.first()
}
