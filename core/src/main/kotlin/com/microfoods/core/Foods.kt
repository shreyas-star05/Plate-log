package com.microfoods.core

/** Nutrients for some amount of food. All numbers are grams except kcal. */
data class Nutrients(
    val kcal: Double = 0.0,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
    val fibre: Double = 0.0,
) {
    operator fun plus(o: Nutrients) = Nutrients(kcal + o.kcal, protein + o.protein, carbs + o.carbs, fat + o.fat, fibre + o.fibre)
    operator fun times(f: Double) = Nutrients(kcal * f, protein * f, carbs * f, fat * f, fibre * f)

    companion object {
        val ZERO = Nutrients()
        fun sum(list: Iterable<Nutrients>) = list.fold(ZERO) { a, b -> a + b }
    }
}

/**
 * One food with its nutrients per 100 g. [units] maps a unit ("piece", "bowl", "cup") to grams for one of it;
 * "katori" is worked out from your katori size times [katoriGPerMl]. [assumed] lists units whose weights are
 * estimates until calibration corrects them.
 */
data class Food(
    val id: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val group: String = "veg",
    val source: String = "",
    val per100: Nutrients,
    val micros: Map<String, Double> = emptyMap(),
    val units: Map<String, Double> = emptyMap(),
    val katoriGPerMl: Double? = null,
    val assumed: List<String> = emptyList(),
    val custom: Boolean = false,
    /** Set when it came from a scan: the next scan of the same pack finds this food at once. */
    val barcode: String? = null,
) {
    fun nutrientsFor(grams: Double): Nutrients = per100 * (grams / 100.0)

    /** Units the model and the draft card may offer for this food, most natural first. */
    fun unitChoices(): List<String> {
        val out = mutableListOf<String>()
        if ("piece" in units) out += "piece"
        if (katoriGPerMl != null) out += "katori"
        for (u in listOf("serving", "bowl", "plate", "glass", "cup", "scoop", "tbsp", "tsp")) if (u in units && u !in out) out += u
        out += "g"
        return out
    }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id, "name" to name, "aliases" to aliases, "group" to group, "source" to source,
        "kcal" to per100.kcal, "protein_g" to per100.protein, "carbs_g" to per100.carbs, "fat_g" to per100.fat,
        "fibre_g" to per100.fibre, "micros" to micros, "units" to units, "katori_g_per_ml" to katoriGPerMl,
        "assumed" to assumed, "custom" to custom, "barcode" to barcode,
    )

    companion object {
        fun fromMap(m: JMap): Food = Food(
            id = m.str("id") ?: error("food without id"),
            name = m.str("name") ?: error("food without name"),
            aliases = m.strs("aliases"),
            group = m.str("group") ?: "veg",
            source = m.str("source") ?: "",
            per100 = Nutrients(
                m.dbl("kcal") ?: 0.0, m.dbl("protein_g") ?: 0.0, m.dbl("carbs_g") ?: 0.0,
                m.dbl("fat_g") ?: 0.0, m.dbl("fibre_g") ?: 0.0,
            ),
            micros = (m.obj("micros") ?: emptyMap()).mapNotNull { (k, v) -> (v as? Number)?.let { k to it.toDouble() } }.toMap(),
            units = (m.obj("units") ?: emptyMap()).mapNotNull { (k, v) -> (v as? Number)?.let { k to it.toDouble() } }.toMap(),
            katoriGPerMl = m.dbl("katori_g_per_ml"),
            assumed = m.strs("assumed"),
            custom = m.bool("custom") ?: false,
            barcode = m.str("barcode"),
        )

        /** A food you add from a nutrition label: values per 100 g, plus how much one piece or scoop weighs. */
        fun fromLabel(
            id: String, name: String, per100: Nutrients, pieceG: Double? = null, scoopG: Double? = null,
            katoriGPerMl: Double? = null, group: String = "veg", source: String = "My label", barcode: String? = null, servingG: Double? = null,
        ): Food {
            val units = linkedMapOf<String, Double>()
            if (pieceG != null && pieceG > 0) units["piece"] = pieceG
            if (scoopG != null && scoopG > 0) units["scoop"] = scoopG
            if (servingG != null && servingG > 0) units["serving"] = servingG
            return Food(id, name, emptyList(), group, source, per100, emptyMap(), units, katoriGPerMl, emptyList(), custom = true, barcode = barcode)
        }
    }
}

/** The food list on the phone: the shipped list plus foods you add. */
class FoodDb(val version: String, val katoriDefaultMl: Double, foods: List<Food>) {
    private val list = foods.toMutableList()
    private val index = HashMap<String, Food>().apply { list.forEach { put(it.id, it) } }
    val foods: List<Food> get() = list

    fun byId(id: String?): Food? = if (id == null) null else index[id]

    fun byBarcode(code: String): Food? = list.firstOrNull { it.barcode == code }

    fun add(food: Food) {
        list.removeAll { it.id == food.id }
        list += food
        index[food.id] = food
    }

    fun remove(id: String) {
        list.removeAll { it.id == id }
        index.remove(id)
    }

    /**
     * Ranked search over names and aliases: exact, starts-with, a word starts with it, every word of the query
     * found, then contains. Foods in [prefer] (your own and recently used) come first within each rank.
     */
    fun search(query: String, limit: Int = 20, prefer: Collection<String> = emptyList()): List<Food> {
        val q = norm(query)
        val preferred = prefer.withIndex().associate { (i, id) -> id to i }
        if (q.isEmpty()) {
            val mine = list.filter { it.custom || it.id in preferred }.sortedBy { preferred[it.id] ?: Int.MAX_VALUE }
            return (mine + list.filter { it.custom.not() && it.id !in preferred }.sortedBy { it.name }).take(limit)
        }
        val words = q.split(' ').filter { it.isNotEmpty() }
        fun score(f: Food): Int {
            val names = listOf(norm(f.name)) + f.aliases.map(::norm)
            return when {
                names.any { it == q } -> 0
                names.any { it.startsWith(q) } -> 1
                names.any { n -> n.split(' ').any { it.startsWith(q) } } -> 2
                names.any { n -> words.all { w -> n.split(' ').any { it.startsWith(w) } } } -> 3
                names.any { it.contains(q) } -> 4
                else -> 9
            }
        }
        return list.map { it to score(it) }.filter { it.second < 9 }
            .sortedWith(compareBy({ it.second }, { if (it.first.custom) 0 else 1 }, { preferred[it.first.id] ?: Int.MAX_VALUE }, { it.first.name.length }, { it.first.name }))
            .take(limit).map { it.first }
    }

    /** A food whose name or alias is exactly [name] (ignoring case and punctuation), if any. */
    fun exact(name: String): Food? {
        val q = norm(name)
        if (q.isEmpty()) return null
        return list.firstOrNull { f -> norm(f.name) == q || f.aliases.any { norm(it) == q } }
    }

    /** One line per food for the AI: "id|name|alias, alias". Short, because it goes with every photo. */
    fun promptLines(): String = list.joinToString("\n") { f ->
        val n = norm(f.name)
        val al = f.aliases.filter { !n.contains(norm(it)) }.take(4).joinToString(", ")
        if (al.isEmpty()) "${f.id}|${f.name}" else "${f.id}|${f.name}|$al"
    }

    fun toJson(): String = Json.write(mapOf("version" to version, "katori_default_ml" to katoriDefaultMl, "foods" to list.map { it.toMap() }))

    companion object {
        fun parse(json: String): FoodDb {
            val m = Json.parseObj(json)
            return FoodDb(m.str("version") ?: "?", m.dbl("katori_default_ml") ?: 150.0, m.objs("foods").map(Food::fromMap))
        }

        fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
    }
}
