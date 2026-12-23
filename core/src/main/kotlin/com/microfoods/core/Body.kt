package com.microfoods.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** One number kept per day about your body or from your watch: how it is named, checked and written to the Sheet. */
data class Metric(val key: String, val label: String, val unit: String, val min: Double, val max: Double, val decimals: Int = 1, val sheet: String = key) {
    fun ok(v: Double?) = v != null && v in min..max
    fun text(v: Double): String = (if (decimals == 0) Math.round(v).toString() else "%.${decimals}f".format(v)) + if (unit.isEmpty()) "" else " $unit"
}

object Metrics {
    val WEIGHT = Metric("weight_kg", "Weight", "kg", 30.0, 250.0)

    /** From the scale's result screen (and a tape for the waist). */
    val BODY = listOf(
        Metric("body_fat_pct", "Body fat", "%", 3.0, 70.0),
        Metric("muscle_kg", "Muscle", "kg", 10.0, 120.0),
        Metric("muscle_pct", "Muscle", "%", 10.0, 95.0),
        Metric("body_water_pct", "Body water", "%", 25.0, 80.0),
        Metric("visceral_fat", "Visceral fat", "", 1.0, 60.0),
        Metric("bmr_kcal", "BMR", "kcal", 700.0, 4000.0, 0),
        Metric("bone_kg", "Bone", "kg", 0.5, 8.0),
        Metric("protein_pct", "Protein", "%", 5.0, 35.0),
        Metric("body_age", "Body age", "years", 10.0, 100.0, 0),
        Metric("waist_cm", "Waist", "cm", 40.0, 200.0),
    )

    /** From the watch, through Health Connect. */
    val WATCH = listOf(
        Metric("steps", "Steps", "", 0.0, 200_000.0, 0),
        Metric("sleep_min", "Sleep", "min", 1.0, 1440.0, 0),
        Metric("resting_hr", "Resting heart rate", "bpm", 25.0, 150.0, 0),
        Metric("workout_min", "Workout", "min", 1.0, 1000.0, 0),
    )

    fun body(key: String): Metric = BODY.first { it.key == key }

    /** Only known keys with believable values. */
    fun clean(m: Map<String, Double>, allowed: List<Metric>): Map<String, Double> =
        allowed.mapNotNull { x -> m[x.key]?.takeIf(x::ok)?.let { x.key to it } }.toMap()

    fun fromJson(o: JMap?): Map<String, Double> = (o ?: emptyMap()).mapNotNull { (k, v) -> (v as? Number)?.let { k to it.toDouble() } }.toMap()
}

/** What a scale's result screen says. */
data class ScaleReading(val weightKg: Double, val body: Map<String, Double>, val date: LocalDate?)

/** A day read from Health Connect: watch numbers, and weight if a scale app put one there. */
data class WatchDay(val watch: Map<String, Double>, val gym: Boolean, val weightKg: Double? = null, val bodyFatPct: Double? = null)

data class TrendPoint(val day: LocalDate, val raw: Double, val trend: Double)

/** What you really burn, worked out from what you ate and how your weight moved. */
sealed class Energy {
    /** Not enough yet; [missing] says what is still needed, in plain words. */
    data class NotYet(val missing: List<String>, val done: Double) : Energy()
    data class Ready(val maintenance: Int, val avgIntake: Int, val kgPerWeek: Double, val spanDays: Int, val readings: Int, val loggedDays: Int) : Energy()
}

object Body {
    private const val KCAL_PER_KG = 7700.0
    const val MIN_READINGS = 4
    const val MIN_SPAN = 14
    const val MIN_LOGGED = 10
    /** A day with less than this is treated as not fully logged. */
    const val FULL_DAY_KCAL = 1000.0

    /** Every weight on record, oldest first. */
    fun weights(data: AppData): List<Pair<LocalDate, Double>> =
        data.days.mapNotNull { d -> d.weightKg?.let { LocalDate.parse(d.day) to it } }.sortedBy { it.first }

    /**
     * The weight trend: each reading moves the line part of the way, more when readings are far apart. Smooths out
     * water and salt swings of a kilo or so, which say nothing about fat.
     */
    fun trend(weights: List<Pair<LocalDate, Double>>, tauDays: Double = 7.0): List<TrendPoint> {
        var t = 0.0
        var last: LocalDate? = null
        return weights.map { (d, w) ->
            t = if (last == null) w else t + (1 - Math.exp(-maxOf(1L, d.toEpochDay() - last!!.toEpochDay()) / tauDays)) * (w - t)
            last = d
            TrendPoint(d, w, t)
        }
    }

    /** kg per day: the straight line that fits the readings best. */
    fun slope(weights: List<Pair<LocalDate, Double>>): Double? {
        if (weights.size < 2) return null
        val xs = weights.map { it.first.toEpochDay().toDouble() }
        val mx = xs.average()
        val my = weights.map { it.second }.average()
        val den = xs.sumOf { (it - mx) * (it - mx) }
        if (den == 0.0) return null
        return weights.indices.sumOf { (xs[it] - mx) * (weights[it].second - my) } / den
    }

    /** Over the last [window] days up to yesterday (today is not finished yet). */
    fun energy(data: AppData, today: LocalDate, window: Int = 28): Energy {
        val to = today.minusDays(1)
        val from = today.minusDays(window.toLong())
        val w = weights(data).filter { it.first in from..today }
        val span = if (w.size < 2) 0 else (w.last().first.toEpochDay() - w.first().first.toEpochDay()).toInt()
        // intake counts only between the first and last weighing, the stretch the weight change belongs to
        val start = w.firstOrNull()?.first ?: from
        val logged = Stats.dayStats(data, maxOf(from, start), to).filter { it.n.kcal >= FULL_DAY_KCAL }
        val missing = mutableListOf<String>()
        if (w.size < MIN_READINGS) missing += "${MIN_READINGS - w.size} more weigh-in${if (MIN_READINGS - w.size == 1) "" else "s"}"
        if (span < MIN_SPAN) missing += "weigh-ins spread over $MIN_SPAN days (now $span)"
        if (logged.size < MIN_LOGGED) missing += "${MIN_LOGGED - logged.size} more fully logged day${if (MIN_LOGGED - logged.size == 1) "" else "s"}"
        if (missing.isNotEmpty()) {
            val done = (minOf(1.0, w.size / MIN_READINGS.toDouble()) + minOf(1.0, span / MIN_SPAN.toDouble()) + minOf(1.0, logged.size / MIN_LOGGED.toDouble())) / 3
            return Energy.NotYet(missing, done)
        }
        val perDay = slope(w)!!
        val intake = logged.map { it.n.kcal }.average()
        val tdee = (intake - perDay * KCAL_PER_KG).coerceIn(1200.0, 5500.0)
        return Energy.Ready((Math.round(tdee / 10) * 10).toInt(), Math.round(intake).toInt(), perDay * 7, span, w.size, logged.size)
    }

    /**
     * A kcal target for losing (or gaining) towards the goal: half a kilo a week, never more than a quarter below what
     * you burn and never under 1,500 kcal.
     */
    fun suggestedTarget(maintenance: Int, weight: Double, goal: Double): Int {
        val raw = when {
            weight > goal + 0.5 -> maxOf(maintenance - 0.5 * KCAL_PER_KG / 7, maintenance * 0.75, 1500.0)
            weight < goal - 0.5 -> maintenance + 250.0
            else -> maintenance.toDouble()
        }
        return (Math.round(raw / 50) * 50).toInt()
    }

    /**
     * True when the worked-out burn is below what a body of this size uses just sitting around (1.2 x BMR): that means
     * meals were not logged, not that you burn little, so the app must not advise eating even less.
     */
    fun looksUnderlogged(maintenance: Int, weight: Double, bmr: Double?): Boolean = maintenance < 1.2 * (bmr ?: (21.5 * weight))

    /** Weeks to the goal at the present rate; null if the weight is not moving towards it. */
    fun weeksToGoal(weight: Double, goal: Double, kgPerWeek: Double): Double? {
        val left = goal - weight
        if (kotlin.math.abs(left) < 0.3) return 0.0
        if (kotlin.math.abs(kgPerWeek) < 0.05 || (left > 0) != (kgPerWeek > 0)) return null
        return left / kgPerWeek
    }

    /** The latest value of a body number on or before [day], with its date. */
    fun latest(data: AppData, key: String, day: LocalDate): Pair<LocalDate, Double>? =
        data.days.filter { key in it.body && it.day <= day.toString() }.maxByOrNull { it.day }?.let { LocalDate.parse(it.day) to it.body.getValue(key) }

    /** Gym days (your chip, or what the watch saw) in the 7 days from [monday]. */
    fun gymDays(data: AppData, monday: LocalDate): Int = (0L..6L).count { data.dayNote(monday.plusDays(it).toString())?.dayType == "Gym" }

    val MUSCLES = listOf("Chest", "Back", "Shoulders", "Arms", "Legs", "Core", "Cardio")

    /** The last day each muscle group was ticked. */
    fun lastTrained(data: AppData): Map<String, LocalDate> {
        val out = HashMap<String, LocalDate>()
        for (d in data.days.sortedBy { it.day }) for (m in d.trained) out[m] = LocalDate.parse(d.day)
        return out
    }

    /**
     * Puts days read from the watch into the diary. Your own entries win: a day type or a weight you set is kept.
     */
    fun mergeWatch(data: AppData, days: Map<LocalDate, WatchDay>): AppData {
        var out = data
        for ((day, w) in days) out = out.editDay(day.toString()) { n ->
            n.copy(
                watch = n.watch + Metrics.clean(w.watch, Metrics.WATCH),
                dayType = n.dayType ?: if (w.gym) "Gym" else null,
                weightKg = n.weightKg ?: w.weightKg?.takeIf(Metrics.WEIGHT::ok)?.let(::round1),
                body = if ("body_fat_pct" in n.body || !Metrics.body("body_fat_pct").ok(w.bodyFatPct)) n.body else n.body + ("body_fat_pct" to w.bodyFatPct!!),
            )
        }
        return out
    }
}

/** Reads what you typed or said without the AI, when every part is plain: "3 chapati, 1 katori varan and 200 g paneer". */
object TextParse {
    private val NUMBERS = mapOf(
        "a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0,
        "nine" to 9.0, "ten" to 10.0, "half" to 0.5, "quarter" to 0.25, "ardha" to 0.5, "ardhi" to 0.5, "aadha" to 0.5, "aadhi" to 0.5, "adha" to 0.5,
        "ek" to 1.0, "don" to 2.0, "do" to 2.0, "teen" to 3.0, "tin" to 3.0, "char" to 4.0, "chaar" to 4.0, "paach" to 5.0, "panch" to 5.0, "dedh" to 1.5, "dhaai" to 2.5, "adich" to 2.5,
    )
    private val SPLIT = Regex("[,;\\n+&]")
    private val JOIN = Regex("\\s+(?:and|aani|ani|aur|with|plus)\\s+", RegexOption.IGNORE_CASE)
    private val GLUED = Regex("(\\d)([a-zA-Z])")

    /** All lines, or null if any part is not certain (then the AI should read it). */
    fun parse(text: String, db: FoodDb): List<DraftItem>? {
        val out = mutableListOf<DraftItem>()
        val parts = text.split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.size > 20) return null
        for (p in parts) {
            val whole = item(p, db)
            if (whole != null) { out += whole; continue }
            val sub = p.split(JOIN)
            if (sub.size < 2) return null
            for (s in sub) out += item(s, db) ?: return null
        }
        return out
    }

    private fun num(t: String): Double? = NUMBERS[t] ?: t.toDoubleOrNull()?.takeIf { it > 0 && it < 5000 } ?: Regex("(\\d+)/(\\d+)").matchEntire(t)?.let {
        val d = it.groupValues[2].toDouble()
        if (d > 0) it.groupValues[1].toDouble() / d else null
    }

    private fun food(words: List<String>, db: FoodDb): Food? {
        if (words.isEmpty()) return null
        val s = words.joinToString(" ")
        return db.exact(s) ?: (if (s.endsWith("es")) db.exact(s.dropLast(2)) else null) ?: if (s.endsWith("s")) db.exact(s.dropLast(1)) else null
    }

    private fun item(part: String, db: FoodDb): DraftItem? {
        val words = GLUED.replace(part.lowercase(), "$1 $2").split(Regex("\\s+")).map { it.trim('.', '(', ')') }.filter { it.isNotEmpty() }.toMutableList()
        if (words.isEmpty()) return null
        // the whole text may itself be a food's name ("dal rice"), numbers included
        food(words, db)?.let { return line(it, null, null) }
        var qty: Double? = null
        var unit: String? = null
        fun takeQty(front: Boolean): Boolean {
            val w = if (front) words.firstOrNull() else words.lastOrNull()
            val n = w?.let(::num) ?: return false
            qty = if (qty == null) n else if (front && n < 1) qty!! + n else return false
            if (front) words.removeAt(0) else words.removeAt(words.size - 1)
            return true
        }
        fun takeUnit(front: Boolean): Boolean {
            val w = (if (front) words.firstOrNull() else words.lastOrNull()) ?: return false
            val u = Units.normalize(w)
            if (unit != null || u !in Units.ALL || words.size < 2 && front) return false
            unit = u
            if (front) words.removeAt(0) else words.removeAt(words.size - 1)
            return true
        }
        if (takeQty(true)) {
            takeQty(true)
            takeUnit(true)
            if (words.firstOrNull() == "of") words.removeAt(0)
        } else {
            // "chapati 3", "paneer 200 g"
            val hadUnit = words.size > 2 && num(words[words.size - 2]) != null && takeUnit(false)
            if (!takeQty(false) && hadUnit) return null
        }
        return line(food(words, db) ?: return null, qty, unit)
    }

    private fun line(f: Food, qty: Double?, unit: String?): DraftItem? {
        val u = unit ?: f.unitChoices().first()
        if (unit == null && u == "g") return null
        if (Units.grams(f, 1.0, u, Portions()) == null) return null
        return DraftItem(foodId = f.id, seenAs = f.name, qty = qty ?: 1.0, unit = u, confidence = 1.0)
    }
}

/** Packaged foods by barcode, from Open Food Facts (free, open, no key). */
object Barcode {
    const val BASE = "https://world.openfoodfacts.org"

    fun clean(code: String): String? = code.filter { it.isDigit() }.takeIf { it.length in 8..14 }

    fun url(base: String, code: String) =
        "$base/api/v2/product/$code.json?fields=product_name,product_name_en,brands,nutriments,serving_quantity,quantity"

    /** The product, or null if it is unknown or has no usable nutrition values. */
    fun parse(json: String): Gemini.LabelResult? {
        val m = runCatching { Json.parseObj(json) }.getOrNull() ?: return null
        val p = m.obj("product") ?: return null
        val n = p.obj("nutriments") ?: return null
        fun v(k: String): Double? = n.dbl(k) ?: n.str(k)?.toDoubleOrNull()
        val kcal = v("energy-kcal_100g") ?: v("energy_100g")?.let { it / 4.184 } ?: return null
        if (kcal <= 0 || kcal > 950) return null
        fun g(k: String) = (v(k) ?: 0.0).coerceIn(0.0, 100.0)
        val per = Nutrients(round1(kcal), g("proteins_100g"), g("carbohydrates_100g"), g("fat_100g"), g("fiber_100g"))
        if (per.protein + per.carbs + per.fat <= 0) return null
        val name = (p.str("product_name_en")?.ifBlank { null } ?: p.str("product_name")).orEmpty().trim()
        val brand = p.str("brands").orEmpty().split(',').first().trim()
        val full = if (brand.isNotEmpty() && !name.contains(brand, ignoreCase = true)) "$brand $name" else name
        val serving = p.dbl("serving_quantity") ?: p.str("serving_quantity")?.toDoubleOrNull()
        return Gemini.LabelResult(full.trim().ifEmpty { "Packaged food" }.take(40), serving?.takeIf { it > 0 && it < 1000 }, per)
    }
}

/** What the widget and the reminders say. */
object Glance {
    data class Now(val kcalLeft: Int, val proteinLeft: Int, val waterMl: Int, val kcalShare: Int, val proteinShare: Int, val meals: Int)

    fun now(data: AppData, today: LocalDate): Now {
        val t = data.totalOn(today.toString())
        val s = data.settings
        fun share(a: Double, b: Double) = if (b <= 0) 0 else Math.round(100 * a / b).toInt().coerceIn(0, 100)
        return Now(
            Math.round(s.kcalTarget - t.kcal).toInt(), maxOf(0, Math.round(s.proteinTarget - t.protein).toInt()),
            data.dayNote(today.toString())?.waterMl ?: 0, share(t.kcal, s.kcalTarget), share(t.protein, s.proteinTarget), data.mealsOn(today.toString()).size,
        )
    }

    fun kcalLine(n: Now): String = if (n.kcalLeft >= 0) "%,d kcal left".format(n.kcalLeft) else "%,d kcal over".format(-n.kcalLeft)
    fun proteinLine(n: Now): String = if (n.proteinLeft > 0) "${n.proteinLeft} g protein to go" else "Protein target reached"
}

object Reminders {
    enum class Kind { LUNCH, DINNER, WEIGH }

    private val HM = Regex("(\\d{1,2}):(\\d{2})")

    /** "14:30" -> 14 to 30, or null if it is not a time. */
    fun time(s: String): Pair<Int, Int>? = HM.matchEntire(s.trim())?.let {
        val h = it.groupValues[1].toInt()
        val m = it.groupValues[2].toInt()
        if (h in 0..23 && m in 0..59) h to m else null
    }

    /** The next time each reminder is due after [nowMs]. */
    fun next(s: Settings, nowMs: Long): Map<Kind, Long> {
        if (!s.remind) return emptyMap()
        val now = java.time.Instant.ofEpochMilli(nowMs).atZone(Days.IST)
        fun at(t: String, sundayOnly: Boolean): Long? {
            val (h, m) = time(t) ?: return null
            var x = now.withHour(h).withMinute(m).withSecond(0).withNano(0)
            while (!x.isAfter(now) || sundayOnly && x.dayOfWeek.value != 7) x = x.plusDays(1)
            return x.toInstant().toEpochMilli()
        }
        return listOf(Kind.LUNCH to at(s.remindLunch, false), Kind.DINNER to at(s.remindDinner, false), Kind.WEIGH to at("09:00", true))
            .mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
    }

    /** Title and text, or null when there is nothing to remind about (already logged, already weighed). */
    fun text(kind: Kind, data: AppData, today: LocalDate): Pair<String, String>? {
        val slots = data.mealsOn(today.toString()).map { it.slot }
        val n = Glance.now(data, today)
        val left = "${Glance.kcalLine(n)}, ${Glance.proteinLine(n).replaceFirstChar { it.lowercase() }}."
        return when (kind) {
            Kind.LUNCH -> if (slots.any { it == "Lunch" || it == "Brunch" }) null else "What did you have for lunch?" to "Speak it, snap it or tap a usual meal. $left"
            Kind.DINNER -> if (slots.any { it == "Dinner" || it == "Late" }) null else "Dinner not logged yet" to left
            Kind.WEIGH -> {
                val last = Body.weights(data).lastOrNull()?.first
                if (last != null && last.isAfter(today.minusDays(5))) null
                else "Sunday weigh-in" to "Step on the scale, then share the result screen to Micro Foods."
            }
        }
    }

    internal val shortDay: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
}
