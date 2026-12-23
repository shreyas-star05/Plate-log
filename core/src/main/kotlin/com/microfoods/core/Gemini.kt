package com.microfoods.core

/**
 * Everything about talking to Gemini that can be tested without a network: the prompts, the response schemas,
 * the request body, reading the reply, and turning errors into plain words. The app only adds the HTTP call.
 *
 * The AI names each item, counts it and guesses its weight. Nutrients come from the food list; only when a dish
 * is not in the list does the app fall back to the AI's own per-100 g estimate, which is marked as an estimate.
 */
object Gemini {
    /** Tried in order: if one is unavailable or out of free quota, the next is used. */
    val MODELS = listOf("gemini-3.8-flash", "gemini-3.5-flash", "gemini-2.5-flash")
    const val BASE = "https://generativelanguage.googleapis.com/v1beta/models/"

    fun url(model: String) = "$BASE$model:generateContent"

    fun modelsToTry(preferred: String): List<String> = (listOf(preferred) + MODELS).filter { it.isNotBlank() }.distinct()

    // ------------------------------------------------------------------------------------------- prompts

    fun mealPrompt(db: FoodDb, hint: String, hasPhoto: Boolean): String = listOf(
        "You log meals for a nutrition tracker. The food is mostly Maharashtrian / Indian home cooking.",
        if (hasPhoto) "Look at the photo and list every distinct food item on the plate or in the bowls."
        else "There is no photo. Read the description and list every food item in it.",
        "For each item:",
        "- food_id: the id of the matching food from the FOOD LIST below (the text before the first |). Use the closest",
        "  home-style match when it is clearly the same dish (varan or amti -> dal, poli -> chapati, matki usal -> matki).",
        "  If nothing in the list is the same dish, use NONE. Never force a wrong match.",
        "- name: a short name for what you see, in the words an Indian home cook would use.",
        "- qty and unit: count pieces (chapati, bhakri, pav, eggs, idli); use katori (a small steel bowl, about 150 ml) for",
        "  dal, bhaji, usal, curd and rice; glass for drinks; tsp or tbsp for ghee, oil, sugar, chutney; scoop for protein powder; g otherwise.",
        "- grams: your estimate of the weight of that item as served.",
        "- confidence: 0 to 1, how sure you are of both the food and the amount.",
        "- kcal_100g, protein_100g, carbs_100g, fat_100g, fibre_100g: your best estimate per 100 g of this item as cooked",
        "  at home (used only if the food is not in the list).",
        "Ghee, butter, oil and sugar mentioned in the hint are separate items (food_id ghee, butter, oil or sugar, unit tsp)",
        "with addon_for set to the name of the item they go on. \"Ghee roti\" means 1 tsp per piece unless the hint gives",
        "an amount. Add no fat that is neither in the hint nor clearly visible.",
        if (hint.isNotBlank()) "HINT from the person (trust it for names, counts and preparation): ${hint.take(300)}" else "No hint was given.",
        "",
        "FOOD LIST (id|name|other names):",
        db.promptLines(),
    ).joinToString("\n")

    fun mealSchema(): Map<String, Any?> = obj(
        props = linkedMapOf(
            "items" to mapOf(
                "type" to "ARRAY",
                "items" to obj(
                    props = linkedMapOf(
                        "food_id" to str("id from the FOOD LIST, or NONE"),
                        "name" to str(null),
                        "qty" to num(),
                        "unit" to mapOf("type" to "STRING", "enum" to Units.ALL),
                        "grams" to num(),
                        "confidence" to num(),
                        "addon_for" to str(null),
                        "kcal_100g" to num(), "protein_100g" to num(), "carbs_100g" to num(), "fat_100g" to num(), "fibre_100g" to num(),
                    ),
                    required = listOf("food_id", "name", "qty", "unit", "grams", "confidence", "kcal_100g", "protein_100g", "carbs_100g", "fat_100g"),
                ),
            ),
            "note" to str(null),
        ),
        required = listOf("items"),
    )

    fun labelPrompt(): String = listOf(
        "This is a photo of a packaged food's nutrition label (Indian packs usually show per 100 g and per serving).",
        "Read it and return the values PER 100 g (convert from per-serving if only that is printed).",
        "name: the product name if visible, else a short description. serving_g: one serving or one scoop in grams, if printed.",
        "If a value is not printed, return 0 for it. If this is not a nutrition label, return all zeros and name \"NOT_A_LABEL\".",
    ).joinToString("\n")

    fun labelSchema(): Map<String, Any?> = obj(
        props = linkedMapOf(
            "name" to str(null), "serving_g" to num(),
            "kcal_100g" to num(), "protein_100g" to num(), "carbs_100g" to num(), "fat_100g" to num(), "fibre_100g" to num(),
        ),
        required = listOf("name", "kcal_100g", "protein_100g", "carbs_100g", "fat_100g"),
    )

    fun recipePrompt(text: String): String = listOf(
        "Work out the nutrition of a home recipe from its ingredients. The cook is in India; use Indian ingredient values.",
        "Add up kcal, protein, carbs (without fibre), fat and fibre of all ingredients as given (raw weights unless it says cooked),",
        "estimate the weight of the finished dish after cooking (water added, absorbed or boiled off), and return values PER 100 g of the finished dish.",
        "name: the dish's name. serving_g: grams of the finished dish in one serving, using the number of servings, katoris or pieces the person gives;",
        "if none is given, use a normal single portion. If the text is not a recipe, return all zeros and name \"NOT_A_LABEL\".",
        "RECIPE from the person: ${text.take(1200)}",
    ).joinToString("\n")

    fun scalePrompt(): String = listOf(
        "This is a screenshot or photo of a body composition scale's result (a Dr Trust scale app, or the scale's own display).",
        "Read the numbers of the latest measurement shown. Weights in kg (convert from lb if needed). Leave out any value that is not shown; never guess.",
        "weight_kg, body_fat_pct, muscle_kg (muscle mass in kg), muscle_pct (muscle or skeletal muscle rate in %), body_water_pct, visceral_fat (level),",
        "bmr_kcal, bone_kg, protein_pct, body_age (metabolic age), date (the day of the measurement as YYYY-MM-DD, only if the year, month and day are shown).",
        "If this is not a scale result, return weight_kg 0.",
    ).joinToString("\n")

    fun scaleSchema(): Map<String, Any?> = obj(
        props = linkedMapOf<String, Any?>("weight_kg" to num()) + Metrics.BODY.filter { it.key != "waist_cm" }.associate { it.key to num() } + mapOf("date" to str("YYYY-MM-DD")),
        required = listOf("weight_kg"),
    )

    /** The reading, or null if there is no believable weight in the answer. Numbers outside a human range are dropped. */
    fun parseScale(text: String, today: java.time.LocalDate): ScaleReading? {
        val m = answerJson(text)
        val w = m.dbl("weight_kg")?.takeIf(Metrics.WEIGHT::ok) ?: return null
        val body = Metrics.clean(Metrics.fromJson(m), Metrics.BODY).filter { (k, v) -> k != "muscle_kg" || v < w }
        val date = m.str("date")?.let { runCatching { java.time.LocalDate.parse(it.trim()) }.getOrNull() }?.takeIf { !it.isAfter(today) && it.isAfter(today.minusYears(2)) }
        return ScaleReading(round1(w), body, date)
    }

    private fun obj(props: Map<String, Any?>, required: List<String>) = mapOf("type" to "OBJECT", "properties" to props, "required" to required)
    private fun str(desc: String?) = if (desc == null) mapOf("type" to "STRING") else mapOf("type" to "STRING", "description" to desc)
    private fun num() = mapOf("type" to "NUMBER")

    // ------------------------------------------------------------------------------------------- request

    /**
     * The JSON body for generateContent. [thinking] asks for little thinking (faster, fewer tokens): Gemini 3
     * models take thinkingLevel, 2.5 models take thinkingBudget. [schema] null = plain JSON mode, used as a
     * fallback if a model rejects the schema.
     */
    fun request(model: String, prompt: String, imageB64: String?, mime: String, schema: Map<String, Any?>?, thinking: Boolean): Map<String, Any?> {
        val parts = mutableListOf<Map<String, Any?>>(mapOf("text" to prompt))
        if (imageB64 != null) parts += mapOf("inlineData" to mapOf("mimeType" to mime, "data" to imageB64))
        val gen = linkedMapOf<String, Any?>("responseMimeType" to "application/json")
        // Gemini 3 is tuned for its default temperature (1.0); lower values can make it loop. 2.5 is steadier at 0.2.
        if (!model.startsWith("gemini-3")) gen["temperature"] = 0.2
        if (schema != null) gen["responseSchema"] = schema
        if (thinking) {
            when {
                model.startsWith("gemini-3") -> gen["thinkingConfig"] = mapOf("thinkingLevel" to "low")
                model.startsWith("gemini-2.5-flash") -> gen["thinkingConfig"] = mapOf("thinkingBudget" to 0)
            }
        }
        return linkedMapOf("contents" to listOf(mapOf("role" to "user", "parts" to parts)), "generationConfig" to gen)
    }

    /** A tiny request for the "Test" button: checks the key and the model without a photo. */
    fun pingRequest(model: String): Map<String, Any?> =
        request(model, "Reply with the JSON {\"ok\": true}.", null, "image/jpeg", null, thinking = true)

    // ------------------------------------------------------------------------------------------- reply

    data class ApiError(val code: Int, val status: String, val message: String) {
        /** Worth trying the next model: not found, out of quota, overloaded. */
        val tryNextModel: Boolean get() = code == 404 || code == 429 || code == 500 || code == 503 || code == 504
        val keyProblem: Boolean
            get() = code == 401 || code == 403 || message.contains("API key", ignoreCase = true) || status == "UNAUTHENTICATED" || status == "PERMISSION_DENIED"
        val thinkingProblem: Boolean get() = code == 400 && message.contains("think", ignoreCase = true)
        val schemaProblem: Boolean get() = code == 400 && (message.contains("schema", ignoreCase = true) || message.contains("response_schema", ignoreCase = true))

        /** What to tell the person, in plain words. */
        fun friendly(): String = when {
            code == -1 -> "No internet connection, or Gemini could not be reached. Check your connection and try again."
            code == -2 -> "Gemini took too long to answer. Try again; a typed description is faster than a photo."
            keyProblem -> "Gemini did not accept your key. Copy it again from aistudio.google.com/app/apikey and paste it in Settings."
            code == 429 -> "Gemini's free limit is used up for now. Try again in a minute; if it keeps happening, try again tomorrow."
            code == 404 -> "That Gemini model is not available to your key. Pick another model in Settings."
            code == 500 || code == 503 || code == 504 -> "Gemini is busy right now. Try again in a minute."
            code == 400 -> "Gemini could not read the request: ${message.take(160)}"
            code == 0 -> message
            else -> "Gemini error $code: ${message.take(160)}"
        }
    }

    data class Reply(val text: String?, val error: ApiError?)

    /** Reads an HTTP reply from generateContent: the answer text, or what went wrong. */
    fun parseReply(httpCode: Int, body: String): Reply {
        val m = runCatching { Json.parseObj(body) }.getOrNull()
        if (m == null) return Reply(null, ApiError(if (httpCode in 200..299) 0 else httpCode, "", "Gemini sent something that is not JSON (HTTP $httpCode)."))
        m.obj("error")?.let { e ->
            return Reply(null, ApiError(e.int("code") ?: httpCode, e.str("status") ?: "", e.str("message") ?: "unknown error"))
        }
        if (httpCode !in 200..299) return Reply(null, ApiError(httpCode, "", "HTTP $httpCode"))
        m.obj("promptFeedback")?.str("blockReason")?.let { return Reply(null, ApiError(0, "BLOCKED", "Gemini declined this photo ($it). Try another photo or type what you ate.")) }
        val cand = m.objs("candidates").firstOrNull() ?: return Reply(null, ApiError(0, "EMPTY", "Gemini returned no answer. Try again."))
        val text = cand.obj("content")?.objs("parts")?.filter { it.bool("thought") != true }?.mapNotNull { it.str("text") }?.joinToString("")
        if (text.isNullOrBlank()) {
            val why = cand.str("finishReason") ?: "no text"
            return Reply(null, ApiError(0, why, "Gemini returned no answer ($why). Try again."))
        }
        return Reply(text, null)
    }

    /** The model's JSON, even if it wrapped it in ```json fences. */
    fun answerJson(text: String): JMap {
        val t = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = t.indexOf('{')
        val end = t.lastIndexOf('}')
        return Json.parseObj(if (start >= 0 && end > start) t.substring(start, end + 1) else t)
    }

    // ------------------------------------------------------------------------------------------- meaning

    data class MealResult(val items: List<DraftItem>, val note: String)

    private fun per100(m: JMap): Nutrients? {
        val k = m.dbl("kcal_100g") ?: return null
        if (k <= 0 || k > 900) return null
        val n = Nutrients(k, (m.dbl("protein_100g") ?: 0.0).coerceIn(0.0, 100.0), (m.dbl("carbs_100g") ?: 0.0).coerceIn(0.0, 100.0),
            (m.dbl("fat_100g") ?: 0.0).coerceIn(0.0, 100.0), (m.dbl("fibre_100g") ?: 0.0).coerceIn(0.0, 100.0))
        return n
    }

    /** Turns the model's answer into draft lines, matched to the food list where possible. */
    fun parseMeal(text: String, db: FoodDb): MealResult {
        val m = answerJson(text)
        val items = m.objs("items").mapNotNull { it ->
            val name = it.str("name")?.trim().orEmpty().ifEmpty { it.str("seen_as")?.trim().orEmpty() }
            val qty = it.dbl("qty")?.takeIf { q -> q > 0 } ?: return@mapNotNull null
            var unit = Units.normalize(it.str("unit")).ifEmpty { "g" }
            val grams = it.dbl("grams")?.takeIf { g -> g > 0 && g < 3000 } ?: it.dbl("est_grams")?.takeIf { g -> g > 0 && g < 3000 }
            val food = db.byId(it.str("food_id")) ?: db.exact(name)
            var q = qty
            if (unit !in Units.ALL) { unit = "g"; q = grams ?: qty }
            DraftItem(
                foodId = food?.id, seenAs = name.ifEmpty { food?.name ?: "Unknown item" }, qty = q, unit = unit,
                confidence = (it.dbl("confidence") ?: 0.0).coerceIn(0.0, 1.0),
                addonFor = it.str("addon_for")?.trim()?.ifEmpty { null },
                aiFoodId = food?.id, aiQty = q, aiUnit = unit, aiGrams = grams,
                estimate = if (food == null) per100(it) else null,
            )
        }
        return MealResult(items, m.str("note") ?: "")
    }

    /** Test mode: adds the photo-only estimate to each item, matched by food (split evenly if it appears twice). */
    fun withNoHint(withHint: MealResult, noHint: MealResult): MealResult {
        fun key(d: DraftItem) = d.foodId ?: FoodDb.norm(d.seenAs)
        val byFood = noHint.items.filter { it.aiGrams != null }.groupBy(::key).mapValues { (_, v) -> v.sumOf { it.aiGrams!! } }
        val counts = withHint.items.groupingBy(::key).eachCount()
        return withHint.copy(items = withHint.items.map { d ->
            val total = byFood[key(d)] ?: return@map d
            d.copy(aiGramsNoHint = total / (counts[key(d)] ?: 1))
        })
    }

    data class LabelResult(val name: String, val servingG: Double?, val per100: Nutrients)

    fun parseLabel(text: String): LabelResult? {
        val m = answerJson(text)
        val name = m.str("name")?.trim().orEmpty()
        val n = per100(m) ?: return null
        if (name == "NOT_A_LABEL") return null
        return LabelResult(name.ifEmpty { "Packaged food" }, m.dbl("serving_g")?.takeIf { it > 0 && it < 1000 }, n)
    }
}
