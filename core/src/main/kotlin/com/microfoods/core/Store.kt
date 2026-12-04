package com.microfoods.core

/** Your settings. Targets are yours (2,300 kcal, 175 g protein) until you change them. */
data class Settings(
    val endpoint: String = "",
    val token: String = "",
    val portions: Portions = Portions(),
    val testMode: Boolean = false,
    val kcalTarget: Double = 2300.0,
    val proteinTarget: Double = 175.0,
    /** Your Gemini key, encrypted on the phone (Android Keystore). Empty = not set. */
    val geminiKeyEnc: String = "",
    val model: String = Gemini.MODELS.first(),
) {
    val connected: Boolean get() = endpoint.startsWith("https://") && token.length >= 16
    val demo: Boolean get() = endpoint == "demo"
    val hasGeminiKey: Boolean get() = geminiKeyEnc.isNotEmpty()

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "endpoint" to endpoint, "token" to token, "portions" to portions.toMap(), "test_mode" to testMode,
        "kcal_target" to kcalTarget, "protein_target" to proteinTarget, "gemini_key_enc" to geminiKeyEnc, "model" to model,
    )

    companion object {
        fun fromMap(m: JMap?): Settings {
            if (m == null) return Settings()
            return Settings(
                endpoint = m.str("endpoint") ?: "", token = m.str("token") ?: "", portions = Portions.fromMap(m.obj("portions")),
                testMode = m.bool("test_mode") ?: false, kcalTarget = m.dbl("kcal_target") ?: 2300.0,
                proteinTarget = m.dbl("protein_target") ?: 175.0, geminiKeyEnc = m.str("gemini_key_enc") ?: "",
                model = m.str("model")?.takeIf { it.startsWith("gemini") } ?: Gemini.MODELS.first(),
            )
        }
    }
}

/** A day's type (Gym, Rest...) and optional weight, waiting to reach the Days tab. */
data class DayNote(val day: String, val dayType: String?, val weightKg: Double?, val synced: Boolean = false) {
    fun toMap(): Map<String, Any?> = linkedMapOf("day" to day, "day_type" to dayType, "weight_kg" to weightKg, "synced" to synced)

    companion object {
        fun fromMap(m: JMap) = DayNote(m.str("day")!!, m.str("day_type"), m.dbl("weight_kg"), m.bool("synced") ?: false)
    }
}

/** How the last attempt to reach the Sheet went, shown in Settings. */
data class SyncInfo(val at: Long, val ok: Boolean, val message: String) {
    fun toMap(): Map<String, Any?> = linkedMapOf("at" to at, "ok" to ok, "message" to message)

    companion object {
        fun fromMap(m: JMap?) = m?.let { SyncInfo(it.lng("at") ?: 0L, it.bool("ok") ?: false, it.str("message") ?: "") }
    }
}

/** Everything the app keeps on the phone, as one JSON document. Meals are saved here before any network call. */
data class AppData(
    val settings: Settings = Settings(),
    val meals: List<Meal> = emptyList(),
    val days: List<DayNote> = emptyList(),
    val customFoods: List<Food> = emptyList(),
    val favourites: List<Favourite> = emptyList(),
    /** Rows already in the Sheet whose status must change (edited -> "replaced", deleted -> "deleted"). */
    val pendingStatus: Map<String, String> = emptyMap(),
    val lastSync: SyncInfo? = null,
    /** Food ids you used most recently, newest first: they come first in search. */
    val recentFoods: List<String> = emptyList(),
) {
    val pendingMeals: List<Meal> get() = meals.filter { !it.synced }
    val pendingDays: List<DayNote> get() = days.filter { !it.synced }
    val pendingCount: Int get() = pendingMeals.size + pendingDays.size + (if (pendingStatus.isEmpty()) 0 else 1)

    fun addMeal(m: Meal) = copy(meals = meals.filter { it.mealId != m.mealId } + m).withRecent(m)

    private fun withRecent(m: Meal): AppData {
        val ids = m.items.mapNotNull { it.foodId }
        return copy(recentFoods = (ids + recentFoods).distinct().take(40))
    }

    /**
     * Replaces a meal you edited. If the old version already reached the Sheet, its rows are marked "replaced"
     * there and the new rows are added; if not, it is simply swapped on the phone.
     */
    fun replaceMeal(old: Meal, new: Meal): AppData {
        val status = if (old.synced) pendingStatus + old.items.associate { it.rowId to "replaced" } else pendingStatus
        return copy(meals = meals.filter { it.mealId != old.mealId } + new.copy(synced = false), pendingStatus = status).withRecent(new)
    }

    fun deleteMeal(old: Meal): AppData {
        val status = if (old.synced) pendingStatus + old.items.associate { it.rowId to "deleted" } else pendingStatus
        return copy(meals = meals.filter { it.mealId != old.mealId }, pendingStatus = status)
    }

    fun meal(id: String): Meal? = meals.firstOrNull { it.mealId == id }

    /** Marks meals as sent. Safe to call twice: the Sheet also ignores row ids it already has. */
    fun markSynced(mealIds: Collection<String>, photoUrls: Map<String, String> = emptyMap()) = copy(meals = meals.map {
        if (it.mealId in mealIds) it.copy(synced = true, photoUrl = photoUrls[it.mealId] ?: it.photoUrl) else it
    })

    /**
     * After a send: [sent] = meal id -> the row ids that went to the Sheet. A meal is marked sent only if it still
     * has exactly those rows. If you edited or deleted it while it was being sent, the rows that went out are marked
     * "replaced" or "deleted" in the Sheet on the next send, so nothing is counted twice.
     */
    fun markSent(sent: Map<String, Set<String>>, photoUrls: Map<String, String> = emptyMap()): AppData {
        var status = pendingStatus
        val updated = meals.map { m ->
            val rows = sent[m.mealId] ?: return@map m
            if (m.items.map { it.rowId }.toSet() == rows) m.copy(synced = true, photoUrl = photoUrls[m.mealId] ?: m.photoUrl)
            else { status = status + rows.filter { r -> m.items.none { it.rowId == r } }.associateWith { "replaced" }; m }
        }
        for ((id, rows) in sent) if (meals.none { it.mealId == id }) status = status + rows.associateWith { "deleted" }
        return copy(meals = updated, pendingStatus = status)
    }

    fun markDaysSynced(dayKeys: Collection<String>) = copy(days = days.map { if (it.day in dayKeys) it.copy(synced = true) else it })

    fun markStatusSynced(rowIds: Collection<String>) = copy(pendingStatus = pendingStatus - rowIds.toSet())

    fun setDay(day: String, dayType: String? = dayNote(day)?.dayType, weightKg: Double? = dayNote(day)?.weightKg) =
        copy(days = days.filter { it.day != day } + DayNote(day, dayType, weightKg, synced = false))

    fun dayNote(day: String): DayNote? = days.firstOrNull { it.day == day }

    fun mealsOn(day: String) = meals.filter { it.day == day }.sortedBy { it.loggedAt }

    fun totalOn(day: String): Nutrients = Nutrients.sum(mealsOn(day).map { it.total })

    /** Your latest weight on or before [day], if any. */
    fun weightOnOrBefore(day: String): Pair<String, Double>? =
        days.filter { it.weightKg != null && it.day <= day }.maxByOrNull { it.day }?.let { it.day to it.weightKg!! }

    fun addFavourite(f: Favourite) = copy(favourites = favourites.filter { it.id != f.id } + f)
    fun removeFavourite(id: String) = copy(favourites = favourites.filter { it.id != id })

    fun toJson(): String = Json.write(linkedMapOf(
        "v" to 2, "settings" to settings.toMap(), "meals" to meals.map { it.toMap() },
        "days" to days.map { it.toMap() }, "custom_foods" to customFoods.map { it.toMap() },
        "favourites" to favourites.map { it.toMap() }, "pending_status" to pendingStatus,
        "last_sync" to lastSync?.toMap(), "recent_foods" to recentFoods,
    ))

    companion object {
        fun parse(json: String?): AppData {
            if (json.isNullOrBlank()) return AppData()
            val m = Json.parseObj(json)
            return AppData(
                Settings.fromMap(m.obj("settings")), m.objs("meals").map(Meal::fromMap),
                m.objs("days").map(DayNote::fromMap), m.objs("custom_foods").map(Food::fromMap),
                m.objs("favourites").map(Favourite::fromMap),
                (m.obj("pending_status") ?: emptyMap()).mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap(),
                SyncInfo.fromMap(m.obj("last_sync")), m.strs("recent_foods"),
            )
        }
    }
}
