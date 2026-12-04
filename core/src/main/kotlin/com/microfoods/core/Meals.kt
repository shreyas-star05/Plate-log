package com.microfoods.core

import java.time.LocalDate
import java.util.UUID

internal fun round1(d: Double) = Math.round(d * 10.0) / 10.0
internal fun round2(d: Double) = Math.round(d * 100.0) / 100.0

private fun Nutrients.toList() = listOf(kcal, protein, carbs, fat, fibre)
private fun nutrientsOf(l: List<Any?>): Nutrients? {
    val p = l.mapNotNull { (it as? Number)?.toDouble() }
    return if (p.size == 5) Nutrients(p[0], p[1], p[2], p[3], p[4]) else null
}

/**
 * One line on the draft card. Three kinds:
 *  - a food from the list ([foodId]): nutrients = the list's values per 100 g x grams;
 *  - an AI estimate ([estimate], per 100 g): for a dish that is not in the list, clearly marked as an estimate;
 *  - a quick add ([fixed]): totals you typed, no grams.
 * The ai* fields keep the model's first answer untouched, so calibration can compare it with what you confirmed.
 */
data class DraftItem(
    val key: String = UUID.randomUUID().toString(),
    val foodId: String?,
    val seenAs: String,
    val qty: Double,
    val unit: String,
    val confidence: Double = 0.0,
    val addonFor: String? = null,
    val aiFoodId: String? = null,
    val aiQty: Double? = null,
    val aiUnit: String? = null,
    val aiGrams: Double? = null,
    val aiGramsNoHint: Double? = null,
    /** Grams you typed, which override count x unit. */
    val manualGrams: Double? = null,
    /** Test and calibration meals: what the kitchen scale said. */
    val weighedG: Double? = null,
    /** The AI's own per-100 g values, used only when the food is not in the list. */
    val estimate: Nutrients? = null,
    /** Quick add: the totals you typed. */
    val fixed: Nutrients? = null,
    /** Grams this line had when it was saved; used only if its food is no longer in the list. */
    val fallbackGrams: Double? = null,
) {
    fun kind(db: FoodDb): String = when {
        fixed != null -> KIND_QUICK
        db.byId(foodId) != null -> KIND_FOOD
        estimate != null -> KIND_ESTIMATE
        else -> KIND_NONE
    }

    /** Grams the model gave, scaled when you change the count in the same unit. */
    private fun scaledAiGrams(): Double? {
        val g = aiGrams ?: return null
        val q = aiQty
        return if (q != null && q > 0 && Units.normalize(aiUnit) == Units.normalize(unit)) g * qty / q else g
    }

    /** Grams from count x unit with your portion sizes; falls back to the model's estimate when the unit has no weight. */
    fun grams(db: FoodDb, p: Portions): Double? {
        if (fixed != null) return null
        manualGrams?.let { return it }
        val u = Units.normalize(unit)
        val food = db.byId(foodId)
        if (food == null) return if (u == "g" || u == "ml") qty else scaledAiGrams() ?: fallbackGrams
        return Units.grams(food, qty, u, p) ?: scaledAiGrams()
    }

    fun gramsSource(db: FoodDb, p: Portions): String = when {
        fixed != null -> "quick"
        manualGrams != null -> "typed"
        db.byId(foodId)?.let { Units.grams(it, qty, unit, p) } != null -> "units"
        db.byId(foodId) == null && Units.normalize(unit) in listOf("g", "ml") -> "typed"
        aiGrams != null -> "model"
        else -> "none"
    }

    fun per100(db: FoodDb): Nutrients? = db.byId(foodId)?.per100 ?: if (fixed == null) estimate else null

    fun nutrients(db: FoodDb, p: Portions): Nutrients? {
        fixed?.let { return it }
        val per = per100(db) ?: return null
        val g = grams(db, p) ?: return null
        return per * (g / 100.0)
    }

    /** Grams the model's own count and unit give with your portion sizes (the "your units" method). */
    fun aiUnitGrams(db: FoodDb, p: Portions): Double? {
        val food = db.byId(aiFoodId ?: foodId) ?: return null
        val q = aiQty ?: return null
        val u = aiUnit ?: return null
        return Units.grams(food, q, u, p)
    }

    fun stepped(delta: Double): DraftItem {
        val step = if (Units.normalize(unit) in listOf("g", "ml")) 10.0 else 0.5
        return copy(qty = maxOf(0.0, qty + delta * step), manualGrams = null)
    }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "key" to key, "food_id" to foodId, "seen_as" to seenAs, "qty" to qty, "unit" to unit, "confidence" to confidence,
        "addon_for" to addonFor, "manual_grams" to manualGrams, "estimate" to estimate?.toList(), "fixed" to fixed?.toList(),
        "fallback_grams" to fallbackGrams,
    )

    companion object {
        const val KIND_FOOD = "food"
        const val KIND_ESTIMATE = "estimate"
        const val KIND_QUICK = "quick"
        const val KIND_NONE = "none"

        fun fromMap(m: JMap) = DraftItem(
            key = m.str("key") ?: UUID.randomUUID().toString(), foodId = m.str("food_id"), seenAs = m.str("seen_as") ?: "",
            qty = m.dbl("qty") ?: 1.0, unit = m.str("unit") ?: "g", confidence = m.dbl("confidence") ?: 1.0,
            addonFor = m.str("addon_for"), manualGrams = m.dbl("manual_grams"),
            estimate = nutrientsOf(m.list("estimate")), fixed = nutrientsOf(m.list("fixed")), fallbackGrams = m.dbl("fallback_grams"),
        )

        /** Quick add: totals you typed, e.g. a restaurant meal. */
        fun quick(name: String, n: Nutrients) = DraftItem(foodId = null, seenAs = name.ifBlank { "Quick add" }, qty = 1.0, unit = "serving", confidence = 1.0, fixed = n)
    }
}

/** A confirmed food item: what becomes one row in the Sheet. */
data class LoggedItem(
    val rowId: String,
    val itemId: String,
    val foodId: String?,
    val name: String,
    val source: String,
    val qty: Double,
    val unit: String,
    val aiFoodId: String?,
    val aiQty: Double?,
    val aiGrams: Double?,
    val aiGramsNoHint: Double?,
    val aiUnitGrams: Double?,
    val grams: Double,
    val gramsSource: String,
    val weighedG: Double?,
    val n: Nutrients,
    val per100: Nutrients?,
    val confidence: Double,
    val addonFor: String?,
    val status: String = "active",
    val kind: String = DraftItem.KIND_FOOD,
    val aiUnit: String? = null,
) {
    /** The id written to the Sheet's food_id column. */
    val sheetFoodId: String
        get() = foodId ?: when (kind) {
            DraftItem.KIND_ESTIMATE -> "AI_ESTIMATE"
            DraftItem.KIND_QUICK -> "QUICK_ADD"
            else -> "UNMATCHED"
        }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "row_id" to rowId, "item_id" to itemId, "food_id" to foodId, "name" to name, "source" to source,
        "qty" to qty, "unit" to unit, "ai_food_id" to aiFoodId, "ai_qty" to aiQty, "ai_grams" to aiGrams,
        "ai_grams_nohint" to aiGramsNoHint, "ai_unit_grams" to aiUnitGrams, "grams" to grams,
        "grams_source" to gramsSource, "weighed_g" to weighedG,
        "kcal" to n.kcal, "protein_g" to n.protein, "carbs_g" to n.carbs, "fat_g" to n.fat, "fibre_g" to n.fibre,
        "per100" to per100?.toList(), "confidence" to confidence, "addon_for" to addonFor, "status" to status, "kind" to kind,
        "ai_unit" to aiUnit,
    )

    /** Back into a draft line: to edit this meal ([keepAi] = true) or to log it again. */
    fun toDraft(keepAi: Boolean): DraftItem {
        val k = kind
        return DraftItem(
            key = if (keepAi) itemId else UUID.randomUUID().toString(),
            foodId = if (k == DraftItem.KIND_FOOD) foodId else null,
            seenAs = name,
            qty = if (k == DraftItem.KIND_ESTIMATE && !keepAi) grams else qty,
            unit = if (k == DraftItem.KIND_ESTIMATE && !keepAi) "g" else unit,
            confidence = if (keepAi) confidence else 1.0,
            addonFor = addonFor,
            aiFoodId = if (keepAi) aiFoodId else null, aiQty = if (keepAi) aiQty else null, aiUnit = if (keepAi) aiUnit else null,
            aiGrams = if (keepAi) aiGrams else null, aiGramsNoHint = if (keepAi) aiGramsNoHint else null,
            manualGrams = if (gramsSource == "typed" && k == DraftItem.KIND_FOOD) grams else null,
            weighedG = if (keepAi) weighedG else null,
            // a list food keeps its values as a fallback, so a meal still adds up if that food was removed later
            estimate = if (k == DraftItem.KIND_ESTIMATE || k == DraftItem.KIND_FOOD) per100 else null,
            fixed = if (k == DraftItem.KIND_QUICK) n else null,
            fallbackGrams = if (k == DraftItem.KIND_FOOD) grams else null,
        )
    }

    companion object {
        fun fromMap(m: JMap): LoggedItem {
            val foodId = m.str("food_id")
            val kind = m.str("kind") ?: if (foodId != null) DraftItem.KIND_FOOD else DraftItem.KIND_NONE
            return LoggedItem(
                rowId = m.str("row_id")!!, itemId = m.str("item_id") ?: m.str("row_id")!!, foodId = foodId,
                name = m.str("name") ?: "", source = m.str("source") ?: "", qty = m.dbl("qty") ?: 0.0,
                unit = m.str("unit") ?: "g", aiFoodId = m.str("ai_food_id"), aiQty = m.dbl("ai_qty"),
                aiGrams = m.dbl("ai_grams"), aiGramsNoHint = m.dbl("ai_grams_nohint"), aiUnitGrams = m.dbl("ai_unit_grams"),
                grams = m.dbl("grams") ?: 0.0, gramsSource = m.str("grams_source") ?: "units", weighedG = m.dbl("weighed_g"),
                n = Nutrients(m.dbl("kcal") ?: 0.0, m.dbl("protein_g") ?: 0.0, m.dbl("carbs_g") ?: 0.0, m.dbl("fat_g") ?: 0.0, m.dbl("fibre_g") ?: 0.0),
                per100 = nutrientsOf(m.list("per100")),
                confidence = m.dbl("confidence") ?: 0.0, addonFor = m.str("addon_for"), status = m.str("status") ?: "active",
                kind = kind, aiUnit = m.str("ai_unit"),
            )
        }
    }
}

data class Meal(
    val mealId: String,
    val loggedAt: Long,
    val day: String,
    val slot: String,
    val hint: String,
    val items: List<LoggedItem>,
    val photoFile: String? = null,
    val photoUrl: String? = null,
    val model: String = "",
    val testMode: Boolean = false,
    /** Items the model found that you deleted on the draft card (counts against identification). */
    val aiItemsDeleted: Int = 0,
    val synced: Boolean = false,
) {
    val total: Nutrients get() = Nutrients.sum(items.filter { it.status == "active" }.map { it.n })
    val unmatched: Int get() = items.count { it.kind == DraftItem.KIND_NONE }
    val estimated: Int get() = items.count { it.kind == DraftItem.KIND_ESTIMATE }

    /** A short line for lists: "3 piece Chapati, 1 katori Dal / varan". */
    fun summary(): String = items.joinToString(", ") { it ->
        when (it.kind) {
            DraftItem.KIND_QUICK -> it.name
            else -> "${fmtQty(it.qty)} ${it.unit} ${it.name}"
        }
    }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "meal_id" to mealId, "logged_at" to loggedAt, "day" to day, "slot" to slot, "hint" to hint,
        "items" to items.map { it.toMap() }, "photo_file" to photoFile, "photo_url" to photoUrl, "model" to model,
        "test_mode" to testMode, "ai_items_deleted" to aiItemsDeleted, "synced" to synced,
    )

    /** Rows for the Sheet's Log tab, keyed by column name (the script matches names, not positions). */
    fun sheetRows(dbVersion: String, appVersion: String, loggedAtText: String): List<Map<String, Any?>> = items.map { it ->
        linkedMapOf(
            "row_id" to it.rowId, "meal_id" to mealId, "item_id" to it.itemId, "logged_at" to loggedAtText,
            "day" to day, "slot" to slot, "item" to it.name, "food_id" to it.sheetFoodId, "source" to it.source,
            "qty" to round2(it.qty), "unit" to it.unit, "ai_qty" to it.aiQty?.let(::round2), "ai_grams" to it.aiGrams?.let(::round1),
            "ai_grams_nohint" to it.aiGramsNoHint?.let(::round1), "ai_unit_grams" to it.aiUnitGrams?.let(::round1),
            "grams" to round1(it.grams), "grams_source" to it.gramsSource, "weighed_g" to it.weighedG?.let(::round1),
            "kcal" to round1(it.n.kcal), "protein_g" to round1(it.n.protein), "carbs_g" to round1(it.n.carbs),
            "fat_g" to round1(it.n.fat), "fibre_g" to round1(it.n.fibre), "addon_for" to it.addonFor,
            "confidence" to round2(it.confidence), "hint" to hint, "photo_url" to photoUrl, "status" to it.status,
            "model" to model, "db_version" to dbVersion, "app_version" to appVersion,
        )
    }

    companion object {
        fun fromMap(m: JMap) = Meal(
            mealId = m.str("meal_id")!!, loggedAt = m.lng("logged_at") ?: 0L, day = m.str("day") ?: "", slot = m.str("slot") ?: "",
            hint = m.str("hint") ?: "", items = m.objs("items").map(LoggedItem::fromMap), photoFile = m.str("photo_file"),
            photoUrl = m.str("photo_url"), model = m.str("model") ?: "", testMode = m.bool("test_mode") ?: false,
            aiItemsDeleted = m.int("ai_items_deleted") ?: 0, synced = m.bool("synced") ?: false,
        )

        /** Column order for the Log tab. The Apps Script creates the header row from this list. */
        val LOG_COLUMNS = listOf(
            "row_id", "meal_id", "item_id", "logged_at", "day", "slot", "item", "food_id", "source", "qty", "unit",
            "ai_qty", "ai_grams", "ai_grams_nohint", "ai_unit_grams", "grams", "grams_source", "weighed_g",
            "kcal", "protein_g", "carbs_g", "fat_g", "fibre_g", "addon_for", "confidence", "hint", "photo_url",
            "status", "model", "db_version", "app_version",
        )

        fun sourceFor(kind: String, food: Food?): String = when (kind) {
            DraftItem.KIND_FOOD -> food?.source ?: ""
            DraftItem.KIND_ESTIMATE -> "AI estimate"
            DraftItem.KIND_QUICK -> "Quick add"
            else -> ""
        }

        /**
         * Turns the draft card into a confirmed meal. Items with no grams (and no quick-add totals) are dropped.
         * [day] overrides the date (logging for an earlier day); otherwise the 4 AM rule decides it.
         */
        fun confirm(
            draft: List<DraftItem>, db: FoodDb, p: Portions, loggedAt: Long, slot: String, hint: String,
            photoFile: String?, photoUrl: String?, model: String, testMode: Boolean, aiItemsDeleted: Int,
            mealId: String = UUID.randomUUID().toString(), newId: () -> String = { UUID.randomUUID().toString() },
            day: LocalDate? = null,
        ): Meal {
            val items = draft.mapNotNull { d ->
                val kind = d.kind(db)
                val food = db.byId(d.foodId)
                val g = d.grams(db, p)
                if (kind != DraftItem.KIND_QUICK && (g == null || g <= 0)) return@mapNotNull null
                if (kind == DraftItem.KIND_QUICK && (d.fixed?.kcal ?: 0.0) <= 0 && (d.fixed?.protein ?: 0.0) <= 0) return@mapNotNull null
                LoggedItem(
                    rowId = newId(), itemId = d.key, foodId = food?.id, name = food?.name ?: d.seenAs,
                    source = sourceFor(kind, food), qty = d.qty, unit = Units.normalize(d.unit), aiFoodId = d.aiFoodId,
                    aiQty = d.aiQty, aiGrams = d.aiGrams, aiGramsNoHint = d.aiGramsNoHint, aiUnitGrams = d.aiUnitGrams(db, p),
                    grams = g ?: 0.0, gramsSource = d.gramsSource(db, p), weighedG = d.weighedG,
                    n = d.nutrients(db, p) ?: Nutrients.ZERO, per100 = d.per100(db),
                    confidence = d.confidence, addonFor = d.addonFor, kind = kind, aiUnit = d.aiUnit,
                )
            }
            val theDay = day ?: Days.dayOf(loggedAt, p.dayEndHour)
            return Meal(mealId, loggedAt, theDay.toString(), slot, hint.trim(), items, photoFile, photoUrl, model, testMode, aiItemsDeleted)
        }
    }
}

/** A meal saved to log again in one tap ("Poha + chai", "Gym shake"). */
data class Favourite(val id: String, val name: String, val slot: String, val items: List<DraftItem>) {
    fun toMap(): Map<String, Any?> = linkedMapOf("id" to id, "name" to name, "slot" to slot, "items" to items.map { it.toMap() })

    companion object {
        fun fromMap(m: JMap) = Favourite(m.str("id") ?: UUID.randomUUID().toString(), m.str("name") ?: "", m.str("slot") ?: "", m.objs("items").map(DraftItem::fromMap))

        fun of(meal: Meal, name: String) = Favourite(
            UUID.randomUUID().toString(), name.ifBlank { meal.items.firstOrNull()?.name ?: "Meal" }, meal.slot,
            meal.items.filter { it.status == "active" }.map { it.toDraft(keepAi = false) },
        )
    }
}

fun fmtQty(q: Double): String = if (q == Math.floor(q)) q.toLong().toString() else "%.1f".format(q)
