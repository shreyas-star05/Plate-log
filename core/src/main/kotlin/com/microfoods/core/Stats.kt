package com.microfoods.core

import java.time.LocalDate

/** One day's totals, with its day type and weight if you entered them. */
data class DayStat(val day: LocalDate, val n: Nutrients, val meals: Int, val dayType: String?, val weightKg: Double?) {
    val logged: Boolean get() = meals > 0
}

data class RangeStats(
    val days: List<DayStat>,
    val avg: Nutrients?,
    val loggedDays: Int,
    /** kcal within 10% of the target. */
    val kcalOnTarget: Int,
    /** protein at least 90% of the target. */
    val proteinOnTarget: Int,
    val gymAvgKcal: Double?,
    val restAvgKcal: Double?,
    val gymAvgProtein: Double?,
    val restAvgProtein: Double?,
    val topKcal: List<Pair<String, Double>>,
    val topProtein: List<Pair<String, Double>>,
    val proteinBySlot: Map<String, Double>,
    val firstWeight: Pair<LocalDate, Double>?,
    val lastWeight: Pair<LocalDate, Double>?,
) {
    val weightChange: Double? get() = if (firstWeight != null && lastWeight != null && firstWeight.first != lastWeight.first) lastWeight.second - firstWeight.second else null
}

object Stats {
    fun dayStats(data: AppData, from: LocalDate, to: LocalDate): List<DayStat> {
        val out = mutableListOf<DayStat>()
        var d = from
        while (!d.isAfter(to)) {
            val key = d.toString()
            val meals = data.mealsOn(key)
            val note = data.dayNote(key)
            out += DayStat(d, Nutrients.sum(meals.map { it.total }), meals.size, note?.dayType, note?.weightKg)
            d = d.plusDays(1)
        }
        return out
    }

    fun range(data: AppData, from: LocalDate, to: LocalDate): RangeStats {
        val s = data.settings
        val days = dayStats(data, from, to)
        val logged = days.filter { it.logged }
        fun avgOf(xs: List<Double>) = if (xs.isEmpty()) null else xs.sum() / xs.size
        val avg = if (logged.isEmpty()) null else Nutrients.sum(logged.map { it.n }) * (1.0 / logged.size)
        val meals = days.flatMap { data.mealsOn(it.day.toString()) }
        val items = meals.flatMap { m -> m.items.filter { it.status == "active" } }
        fun top(sel: (LoggedItem) -> Double) = items.groupBy { it.name }.mapValues { (_, v) -> v.sumOf(sel) }
            .entries.sortedByDescending { it.value }.take(5).map { it.key to it.value }.filter { it.second > 0 }
        val bySlot = meals.groupBy { it.slot }.mapValues { (_, v) -> v.sumOf { it.total.protein } / maxOf(1, logged.size) }
        val weights = days.mapNotNull { d -> d.weightKg?.let { d.day to it } }
        val gym = logged.filter { it.dayType == "Gym" }
        val rest = logged.filter { it.dayType == "Rest" }
        return RangeStats(
            days = days, avg = avg, loggedDays = logged.size,
            kcalOnTarget = logged.count { kotlin.math.abs(it.n.kcal - s.kcalTarget) <= 0.1 * s.kcalTarget },
            proteinOnTarget = logged.count { it.n.protein >= 0.9 * s.proteinTarget },
            gymAvgKcal = avgOf(gym.map { it.n.kcal }), restAvgKcal = avgOf(rest.map { it.n.kcal }),
            gymAvgProtein = avgOf(gym.map { it.n.protein }), restAvgProtein = avgOf(rest.map { it.n.protein }),
            topKcal = top { it.n.kcal }, topProtein = top { it.n.protein }, proteinBySlot = bySlot,
            firstWeight = weights.firstOrNull(), lastWeight = weights.lastOrNull(),
        )
    }
}

/** CSV and the ready-made prompt for "Send to Claude". */
object Export {
    val CSV_COLUMNS = listOf("day", "day_type", "weight_kg", "slot", "time", "item", "qty", "unit", "grams", "kcal", "protein_g", "carbs_g", "fat_g", "fibre_g", "source", "confidence")

    private fun cell(v: Any?): String {
        val s = when (v) {
            null -> ""
            is Double -> if (v == Math.floor(v) && kotlin.math.abs(v) < 1e9) v.toLong().toString() else "%.1f".format(v)
            else -> v.toString()
        }
        return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    fun csv(data: AppData, from: LocalDate, to: LocalDate, timeOf: (Long) -> String): String {
        val sb = StringBuilder(CSV_COLUMNS.joinToString(",")).append('\n')
        var d = from
        while (!d.isAfter(to)) {
            val key = d.toString()
            val note = data.dayNote(key)
            for (m in data.mealsOn(key)) for (it in m.items.filter { x -> x.status == "active" }) {
                sb.append(listOf(key, note?.dayType, note?.weightKg, m.slot, timeOf(m.loggedAt), it.name, it.qty, it.unit,
                    if (it.kind == DraftItem.KIND_QUICK) null else round1(it.grams), round1(it.n.kcal), round1(it.n.protein),
                    round1(it.n.carbs), round1(it.n.fat), round1(it.n.fibre), it.source.ifEmpty { it.kind }, round2(it.confidence),
                ).joinToString(",") { v -> cell(v) }).append('\n')
            }
            d = d.plusDays(1)
        }
        return sb.toString()
    }

    /** One line per day: type, weight, body, water, watch. */
    fun daysCsv(data: AppData, from: LocalDate, to: LocalDate): String {
        val cols = DayNote.SHEET_COLUMNS.filter { it != "notes" }
        val rows = data.days.filter { it.day >= from.toString() && it.day <= to.toString() }.sortedBy { it.day }.map { it.sheetRow() }
        val used = cols.filter { c -> c == "day" || rows.any { it[c] != null } }
        return (listOf(used.joinToString(",")) + rows.map { r -> used.joinToString(",") { cell(r[it]) } }).joinToString("\n")
    }

    /** The prompt that goes above the CSV: asks Claude for exact findings, not generic tips. */
    fun claudePrompt(data: AppData, from: LocalDate, to: LocalDate, timeOf: (Long) -> String): String {
        val s = data.settings
        val st = Stats.range(data, from, to)
        val totalDays = st.days.size
        return """
            |You are analysing my food log. Use only the data below; say "not in the data" rather than guessing.
            |
            |Me: male, 5'10", fat loss with muscle gain, gym 4-5 days a week.
            |Targets: ${fmt0(s.kcalTarget)} kcal and ${fmt0(s.proteinTarget)} g protein a day${vegText(s)}. Home food is Maharashtrian. Goal weight ${fmtQty(s.goalWeight)} kg.
            |Range: $from to $to (${st.loggedDays} of $totalDays days have meals logged).
            |
            |Rows marked source "AI estimate" use the AI's own nutrient values (the dish was not in my food list); "Quick add" rows are totals I typed.
            |Rows with confidence below 0.5 are uncertain: report them separately and don't let them drive conclusions.
            |
            |Answer in this order, each point with the exact numbers and dates behind it:
            |1. Averages per logged day vs target (kcal, protein), and how many days hit each target.
            |2. Gym days vs rest days: kcal and protein difference.
            |3. Protein by meal slot: which slot is short, and by how many grams on average.
            |4. The 5 foods that supplied the most kcal, and the 5 that supplied the most protein.
            |5. Patterns worth changing, at most 3: each with the rows that show it and one concrete swap from foods already in this log.
            |6. Weight trend, if there are 2 or more readings, against average intake.
            |7. Logging gaps: days or slots that look missing.
            |8. Body, sleep, steps and water, only where the DAYS table has them: what moved, and whether it lines up with the food.
            |
            |DAYS (CSV):
            |${daysCsv(data, from, to)}
            |
            |FOOD (CSV):
            |${csv(data, from, to, timeOf)}
        """.trimMargin()
    }

    private fun vegText(s: Settings) = if (s.vegDays.isEmpty()) "" else "; no non-veg on " + s.vegDays.sorted().joinToString(" and ") { java.time.DayOfWeek.of(it).name.lowercase().replaceFirstChar(Char::uppercase) }

    private fun fmt0(x: Double) = Math.round(x).toString()
}
