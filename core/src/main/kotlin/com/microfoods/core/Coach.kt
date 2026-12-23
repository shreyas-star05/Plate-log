package com.microfoods.core

import java.time.LocalDate

/** A daily target for a vitamin or mineral. */
data class Micro(val key: String, val label: String, val unit: String, val target: Double)

data class MicroLine(val m: Micro, val avg: Double) { val share: Double get() = avg / m.target }

data class MicroReport(val lines: List<MicroLine>, val days: Int, /** Share of the kcal that came from foods with vitamin data. */ val coverage: Double)

/** A food in a normal portion: what the app suggests eating next. */
data class Portion(val food: Food, val qty: Double, val unit: String, val grams: Double) {
    val n: Nutrients get() = food.nutrientsFor(grams)
    fun text(): String {
        val name = food.name.replace(Regex("\\s*\\([^)]*\\)"), "")
        return if (unit == "piece") "${fmtQty(qty)} ${name.replaceFirstChar { it.lowercase() }}" else "${fmtQty(qty)} $unit ${name.replaceFirstChar { it.lowercase() }}"
    }
    fun toDraft() = DraftItem(foodId = food.id, seenAs = food.name, qty = qty, unit = unit, confidence = 1.0)
}

object Coach {
    /** ICMR-NIN 2020 recommended daily allowances for an adult man (nin.res.in brief note, table 3). */
    val MICROS = listOf(
        Micro("calcium_mg", "Calcium", "mg", 1000.0), Micro("iron_mg", "Iron", "mg", 19.0), Micro("zinc_mg", "Zinc", "mg", 17.0),
        Micro("magnesium_mg", "Magnesium", "mg", 440.0), Micro("folate_ug", "Folate", "µg", 300.0), Micro("vitc_mg", "Vitamin C", "mg", 80.0),
        Micro("vita_ug", "Vitamin A", "µg", 1000.0),
    )

    /** Everyday foods in the portion one would eat: the pool for suggestions. */
    private val POOL = listOf(
        Triple("egg_boiled", 2.0, "piece"), Triple("egg_white", 4.0, "piece"), Triple("paneer", 100.0, "g"), Triple("tofu", 100.0, "g"), Triple("chicken_breast", 1.0, "piece"),
        Triple("whey", 1.0, "scoop"), Triple("greek_yogurt", 1.0, "katori"), Triple("dahi", 1.0, "katori"), Triple("milk", 1.0, "glass"), Triple("chaas", 1.0, "glass"),
        Triple("soya_chunks", 1.0, "katori"), Triple("roasted_chana", 40.0, "g"), Triple("peanuts", 30.0, "g"), Triple("chickpeas", 1.0, "katori"), Triple("sprouts", 1.0, "katori"),
        Triple("besan_chilla", 1.0, "piece"), Triple("pithla", 1.0, "bowl"), Triple("rajma", 1.0, "katori"), Triple("moong_dal", 1.0, "katori"), Triple("matki", 1.0, "katori"),
        Triple("fish_curry", 1.0, "katori"), Triple("almonds", 10.0, "piece"), Triple("cashews", 10.0, "piece"), Triple("flax", 1.0, "tbsp"), Triple("nachni_bhakri", 1.0, "piece"),
        Triple("bajra_bhakri", 1.0, "piece"), Triple("jowar_bhakri", 1.0, "piece"), Triple("palak_paneer", 1.0, "katori"), Triple("guava", 1.0, "piece"), Triple("orange", 1.0, "piece"),
        Triple("papaya", 1.0, "cup"), Triple("mango", 1.0, "piece"), Triple("banana", 1.0, "piece"), Triple("carrot", 1.0, "piece"), Triple("dates", 3.0, "piece"),
    )

    private fun pool(data: AppData, db: FoodDb): List<Portion> {
        val p = data.settings.portions
        val mine = data.customFoods.filter { it.per100.protein >= 15 }.map { f ->
            val u = f.unitChoices().first()
            Triple(f.id, if (u == "g") 50.0 else 1.0, u)
        }
        // your own scanned whey replaces the typical one
        val ownWhey = data.customFoods.any { it.per100.protein >= 60 }
        return (mine + POOL.filter { !(ownWhey && it.first == "whey") }).mapNotNull { (id, q, u) ->
            val f = db.byId(id) ?: return@mapNotNull null
            Units.grams(f, q, u, p)?.takeIf { it > 0 }?.let { Portion(f, q, u, it) }
        }
    }

    fun isVegDay(data: AppData, day: LocalDate): Boolean = day.dayOfWeek.value in data.settings.vegDays

    /** Foods that fit what is left of the day, most useful protein first. Empty when protein is done or kcal are used up. */
    fun next(data: AppData, db: FoodDb, day: LocalDate, limit: Int = 4): List<Portion> {
        val t = data.totalOn(day.toString())
        val kcalLeft = data.settings.kcalTarget - t.kcal
        val proteinLeft = data.settings.proteinTarget - t.protein
        if (proteinLeft < 8 || kcalLeft < 60) return emptyList()
        val eaten = data.mealsOn(day.toString()).flatMap { m -> m.items.mapNotNull { it.foodId } }.toSet()
        // how protein-rich the rest of the day must be: share of the remaining kcal that has to be protein
        val need = (proteinLeft * 4 / kcalLeft).coerceIn(0.1, 1.0)
        return pool(data, db)
            .filter { it.food.group == "veg" || !isVegDay(data, day) }
            .filter { it.n.kcal <= kcalLeft && it.n.protein >= 6 }
            .map { x ->
                val density = x.n.protein * 4 / x.n.kcal
                val fit = minOf(1.0, density / need)
                x to minOf(x.n.protein, proteinLeft) * (0.4 + fit) * (if (x.food.id in eaten) 0.6 else 1.0)
            }
            .sortedByDescending { it.second }.map { it.first }.distinctBy { it.food.id }.take(limit)
    }

    fun micros(data: AppData, db: FoodDb, from: LocalDate, to: LocalDate): MicroReport? {
        val sum = HashMap<String, Double>()
        var kcalAll = 0.0
        var kcalKnown = 0.0
        var days = 0
        var d = from
        while (!d.isAfter(to)) {
            val meals = data.mealsOn(d.toString())
            if (meals.isNotEmpty()) days++
            for (it in meals.flatMap { m -> m.items.filter { x -> x.status == "active" } }) {
                kcalAll += it.n.kcal
                val mic = db.byId(it.foodId)?.micros?.takeIf { x -> x.isNotEmpty() } ?: continue
                kcalKnown += it.n.kcal
                for ((k, v) in mic) sum[k] = (sum[k] ?: 0.0) + v * it.grams / 100
            }
            d = d.plusDays(1)
        }
        if (days == 0 || kcalAll <= 0) return null
        return MicroReport(MICROS.map { MicroLine(it, (sum[it.key] ?: 0.0) / days) }, days, kcalKnown / kcalAll)
    }

    /** Foods with the most of one vitamin or mineral in a normal portion. */
    fun sources(key: String, data: AppData, db: FoodDb, limit: Int = 3, vegOnly: Boolean = false): List<Pair<Portion, Double>> =
        pool(data, db).filter { !vegOnly || it.food.group == "veg" }
            .map { it to (it.food.micros[key] ?: 0.0) * it.grams / 100 }.filter { it.second > 0 }
            .sortedByDescending { it.second }.take(limit)

    /** Days in a row with something logged, up to today (or yesterday, if today has nothing yet). */
    fun streak(data: AppData, today: LocalDate): Int {
        val logged = data.meals.map { it.day }.toHashSet()
        var d = if (today.toString() in logged) today else today.minusDays(1)
        var n = 0
        while (d.toString() in logged) { n++; d = d.minusDays(1) }
        return n
    }

    /** Different meals you logged before, the ones from this slot first, then the most often eaten and the newest. */
    fun usual(meals: List<Meal>, slot: String, limit: Int = 6): List<Meal> {
        fun id(m: Meal) = m.items.map { it.name }.sorted().joinToString("|")
        val count = meals.groupingBy(::id).eachCount()
        return meals.sortedByDescending { it.loggedAt }.distinctBy(::id)
            .sortedWith(compareByDescending<Meal> { it.slot == slot }.thenByDescending { minOf(count.getValue(id(it)), 5) }.thenByDescending { it.loggedAt }).take(limit)
    }
}
