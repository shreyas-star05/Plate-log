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
    val fatTarget: Double = 65.0,
    val fibreTarget: Double = 32.0,
    val waterTargetMl: Int = 3000,
    val goalWeight: Double = 76.0,
    val gymTarget: Int = 4,
    /** Days with no meat, fish or egg suggestions: 1 = Monday ... 7 = Sunday. */
    val vegDays: Set<Int> = setOf(1, 4),
    /** Things to tick off each day: "Creatine 5 g", "Vitamin D". */
    val supplements: List<String> = emptyList(),
    val remind: Boolean = false,
    val remindLunch: String = "15:30",
    val remindDinner: String = "23:15",
    /** "auto" follows the phone, "light" or "dark" fixes it. */
    val look: String = "auto",
    val watchOn: Boolean = false,
    /** The newest version of the Sheet script seen answering. */
    val scriptVersion: Int = 0,
) {
    /** Whatever kcal protein and fat leave over. */
    val carbsTarget: Double get() = maxOf(0.0, (kcalTarget - 4 * proteinTarget - 9 * fatTarget) / 4)
    val connected: Boolean get() = endpoint.startsWith("https://") && token.length >= 16
    val demo: Boolean get() = endpoint == "demo"
    val hasGeminiKey: Boolean get() = geminiKeyEnc.isNotEmpty()

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "endpoint" to endpoint, "token" to token, "portions" to portions.toMap(), "test_mode" to testMode,
        "kcal_target" to kcalTarget, "protein_target" to proteinTarget, "gemini_key_enc" to geminiKeyEnc, "model" to model,
        "fat_target" to fatTarget, "fibre_target" to fibreTarget, "water_target_ml" to waterTargetMl, "goal_weight" to goalWeight,
        "gym_target" to gymTarget, "veg_days" to vegDays.sorted(), "supplements" to supplements, "remind" to remind,
        "remind_lunch" to remindLunch, "remind_dinner" to remindDinner, "look" to look, "watch_on" to watchOn, "script_version" to scriptVersion,
    )

    companion object {
        fun fromMap(m: JMap?): Settings {
            if (m == null) return Settings()
            return Settings(
                endpoint = m.str("endpoint") ?: "", token = m.str("token") ?: "", portions = Portions.fromMap(m.obj("portions")),
                testMode = m.bool("test_mode") ?: false, kcalTarget = m.dbl("kcal_target") ?: 2300.0,
                proteinTarget = m.dbl("protein_target") ?: 175.0, geminiKeyEnc = m.str("gemini_key_enc") ?: "",
                model = m.str("model")?.takeIf { it.startsWith("gemini") } ?: Gemini.MODELS.first(),
                fatTarget = m.dbl("fat_target") ?: 65.0, fibreTarget = m.dbl("fibre_target") ?: 32.0,
                waterTargetMl = m.int("water_target_ml") ?: 3000, goalWeight = m.dbl("goal_weight") ?: 76.0, gymTarget = m.int("gym_target") ?: 4,
                vegDays = if ("veg_days" in m) m.list("veg_days").mapNotNull { (it as? Number)?.toInt() }.filter { it in 1..7 }.toSet() else setOf(1, 4),
                supplements = m.strs("supplements"), remind = m.bool("remind") ?: false,
                remindLunch = m.str("remind_lunch") ?: "15:30", remindDinner = m.str("remind_dinner") ?: "23:15",
                look = m.str("look") ?: "auto", watchOn = m.bool("watch_on") ?: false, scriptVersion = m.int("script_version") ?: 0,
            )
        }
    }
}

/** Everything kept about a day besides its meals: type, weight and body readings, water, ticks, watch numbers. */
data class DayNote(
    val day: String,
    val dayType: String?,
    val weightKg: Double?,
    val synced: Boolean = false,
    val waterMl: Int = 0,
    /** Scale and tape readings, by [Metrics.BODY] key. */
    val body: Map<String, Double> = emptyMap(),
    /** Watch numbers, by [Metrics.WATCH] key. */
    val watch: Map<String, Double> = emptyMap(),
    /** Supplements ticked. */
    val taken: List<String> = emptyList(),
    /** Muscle groups ticked. */
    val trained: List<String> = emptyList(),
    /** Progress photo: a file name in the app's private folder. Never sent anywhere. */
    val photo: String? = null,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "day" to day, "day_type" to dayType, "weight_kg" to weightKg, "synced" to synced, "water_ml" to waterMl, "body" to body,
        "watch" to watch, "taken" to taken, "trained" to trained, "photo" to photo,
    )

    /** What the Sheet's Days tab gets, by column name. The progress photo is left out on purpose. */
    fun sheetRow(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "day" to day, "day_type" to dayType, "weight_kg" to weightKg, "water_ml" to waterMl.takeIf { it > 0 },
    ) + Metrics.BODY.associate { it.sheet to body[it.key] } + mapOf(
        "steps" to watch["steps"], "sleep_h" to watch["sleep_min"]?.let { round1(it / 60) }, "resting_hr" to watch["resting_hr"],
        "workout_min" to watch["workout_min"], "trained" to trained.joinToString(", ").ifEmpty { null }, "supplements" to taken.joinToString(", ").ifEmpty { null },
    )

    companion object {
        /** Column order of the Days tab (the script's list must match; a test checks it). */
        val SHEET_COLUMNS = listOf("day", "day_type", "weight_kg", "notes", "water_ml") + Metrics.BODY.map { it.sheet } +
            listOf("steps", "sleep_h", "resting_hr", "workout_min", "trained", "supplements")

        fun fromMap(m: JMap) = DayNote(
            m.str("day")!!, m.str("day_type"), m.dbl("weight_kg"), m.bool("synced") ?: false, m.int("water_ml") ?: 0,
            Metrics.fromJson(m.obj("body")), Metrics.fromJson(m.obj("watch")), m.strs("taken"), m.strs("trained"), m.str("photo"),
        )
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

    /** After a send: a day changed while it was on its way (another glass of water) stays waiting. */
    fun markDaysSent(sent: List<DayNote>): AppData {
        val by = sent.associateBy { it.day }
        return copy(days = days.map { if (by[it.day] == it) it.copy(synced = true) else it })
    }

    /** The Sheet's script was updated to one that keeps water, body and watch columns: send those days again. */
    fun onScriptVersion(v: Int): AppData {
        if (v <= settings.scriptVersion) return this
        val resend = v >= 3 && settings.scriptVersion < 3
        return copy(settings = settings.copy(scriptVersion = v), days = if (resend) days.map { it.copy(synced = false) } else days)
    }

    fun markStatusSynced(rowIds: Collection<String>) = copy(pendingStatus = pendingStatus - rowIds.toSet())

    fun editDay(day: String, change: (DayNote) -> DayNote): AppData {
        val old = dayNote(day) ?: DayNote(day, null, null)
        val new = change(old)
        return if (new == old) this else copy(days = days.filter { it.day != day } + new.copy(synced = false))
    }

    fun setDay(day: String, dayType: String? = dayNote(day)?.dayType, weightKg: Double? = dayNote(day)?.weightKg) =
        editDay(day) { it.copy(dayType = dayType, weightKg = weightKg) }

    fun dayNote(day: String): DayNote? = days.firstOrNull { it.day == day }

    fun mealsOn(day: String) = meals.filter { it.day == day }.sortedBy { it.loggedAt }

    fun totalOn(day: String): Nutrients = Nutrients.sum(mealsOn(day).map { it.total })

    /** Your latest weight on or before [day], if any. */
    fun weightOnOrBefore(day: String): Pair<String, Double>? =
        days.filter { it.weightKg != null && it.day <= day }.maxByOrNull { it.day }?.let { it.day to it.weightKg!! }

    fun addFavourite(f: Favourite) = copy(favourites = favourites.filter { it.id != f.id } + f)
    fun removeFavourite(id: String) = copy(favourites = favourites.filter { it.id != id })

    fun toJson(): String = Json.write(linkedMapOf(
        "v" to 3, "settings" to settings.toMap(), "meals" to meals.map { it.toMap() },
        "days" to days.map { it.toMap() }, "custom_foods" to customFoods.map { it.toMap() },
        "favourites" to favourites.map { it.toMap() }, "pending_status" to pendingStatus,
        "last_sync" to lastSync?.toMap(), "recent_foods" to recentFoods,
    ))

    /** A backup to keep in Drive or send to yourself: everything except the Gemini key and the Sheet token. */
    fun backupJson(): String = copy(settings = settings.copy(geminiKeyEnc = "", token = "")).toJson()

    /** This phone's data replaced by a backup; the key, link and token already on this phone stay. */
    fun restoredFrom(json: String): AppData {
        require("\"meals\"" in json) { "not a Micro Foods backup" }
        val b = parse(json)
        return b.copy(settings = b.settings.copy(
            geminiKeyEnc = settings.geminiKeyEnc, token = settings.token, endpoint = settings.endpoint.ifEmpty { b.settings.endpoint }, watchOn = settings.watchOn))
    }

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
