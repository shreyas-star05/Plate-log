package com.microfoods.core

import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * Every check on the core, as plain functions so they run the same under JUnit in CI and from a plain main.
 * Expected numbers are worked out by hand from data/foods.json values, not copied from the code's output.
 */
object Checks {
    class Failure(val name: String, val why: String)

    private val failures = mutableListOf<Failure>()
    private var count = 0
    private var current = ""

    private fun near(a: Double?, b: Double, tol: Double = 0.05, what: String = "") {
        if (a == null || abs(a - b) > tol) throw AssertionError("$what expected $b, got $a")
    }

    private fun yes(c: Boolean, what: String) { if (!c) throw AssertionError(what) }

    private fun eq(a: Any?, b: Any?, what: String = "") { if (a != b) throw AssertionError("$what expected <$b>, got <$a>") }

    private fun check(name: String, body: () -> Unit) {
        count++; current = name
        try { body() } catch (t: Throwable) { failures += Failure(name, t.message ?: t.toString()) }
    }

    private val db: FoodDb by lazy { FoodDb.parse(File("data/foods.json").readText()) }

    private fun ist(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, Days.IST).toInstant().toEpochMilli()

    fun runAll(): Pair<Int, List<Failure>> {
        failures.clear(); count = 0

        // ---------- the shipped food list ----------
        check("food list loads with unique ids") {
            yes(db.foods.size >= 35, "only ${db.foods.size} foods")
            eq(db.foods.map { it.id }.toSet().size, db.foods.size, "duplicate ids")
        }
        check("every food's kcal matches its own protein, carbs, fat and fibre within 15%") {
            for (f in db.foods) {
                val p = f.per100
                val atw = 4 * p.protein + 4 * p.carbs + 9 * p.fat + 2 * p.fibre
                yes(p.kcal > 0 && abs(atw - p.kcal) / p.kcal <= 0.15, "${f.id}: ${p.kcal} kcal vs $atw from macros")
            }
        }
        check("no dish carries frying oil as eaten (fat above 50 g per 100 g), except fats themselves") {
            for (f in db.foods.filter { it.group != "addon" && it.id !in listOf("peanuts", "peanut_butter") }) yes(f.per100.fat <= 50, "${f.id}: fat ${f.per100.fat}")
        }
        check("every food can be portioned and every unit weight is sensible") {
            for (f in db.foods) {
                yes(f.units.isNotEmpty(), "${f.id} has no units")
                for ((u, g) in f.units) yes(g > 0 && g < 700, "${f.id} $u = $g g")
            }
        }
        check("egg comes from USDA, not INDB's 45 kcal boiled egg") {
            val e = db.byId("egg_boiled")!!
            near(e.per100.kcal, 155.0, what = "kcal"); near(e.per100.protein, 12.58, what = "protein")
            yes(e.source.contains("USDA"), "source ${e.source}")
        }
        check("chapati is INDB ASC096 at 202.3 kcal/100 g, 36 g a piece") {
            val c = db.byId("chapati")!!
            near(c.per100.kcal, 202.311, 0.01); near(c.units["piece"], 36.0); eq(c.source, "INDB ASC096")
        }

        // ---------- search ----------
        check("Marathi and Hindi names find the right food") {
            eq(db.search("bhendi").first().id, "bhindi", "bhendi")
            eq(db.search("varan").first().id, "dal", "varan")
            eq(db.search("poli").first().id, "chapati", "poli")
            eq(db.search("matki").first().id, "matki", "matki")
            eq(db.search("taak").first().id, "chaas", "taak")
            eq(db.search("ghee").first().id, "ghee", "ghee")
        }
        check("search ignores case and punctuation, and an empty query lists foods") {
            eq(db.search("  BHENDI-bhaji ").first().id, "bhindi")
            yes(db.search("").size == 20, "empty query should list 20")
            yes(db.search("zzzz").isEmpty(), "nonsense should find nothing")
        }
        check("the list sent to the model has one short line per food: id|name|other names") {
            val lines = db.promptLines().lines()
            eq(lines.size, db.foods.size)
            eq(lines.first { it.startsWith("chapati|") }, "chapati|Chapati|poli, roti, phulka, chapathi")
            yes(lines.all { it.count { c -> c == '|' } in 1..2 }, "a line with extra |")
            yes(db.promptLines().length < 45_000, "list too long for every photo: ${db.promptLines().length}")
        }
        check("everyday names find the new foods; your recent foods come first") {
            eq(db.search("puran poli").first().id, "asc467", "puran poli")
            eq(db.search("kaju").first().id, "cashews", "kaju")
            eq(db.search("chole").first().id, "chickpeas", "chole")
            eq(db.search("dal").first().id, "dal", "dal")
            eq(db.search("amba").first().id, "mango", "amba")
            eq(db.exact("Varan")?.id, "dal"); eq(db.exact("bhakri")?.id, "jowar_bhakri")
            val recent = db.search("dal", prefer = listOf("moong_dal")).take(2).map { it.id }
            eq(recent.first(), "dal", "an exact name still wins over a recent food")
            eq(db.search("", prefer = listOf("matki", "chai")).take(2).map { it.id }, listOf("matki", "chai"))
        }

        // ---------- portions ----------
        val p0 = Portions()
        check("3 chapati at the default 36 g = 108 g = 218.5 kcal") {
            val c = db.byId("chapati")!!
            near(Units.grams(c, 3.0, "piece", p0), 108.0)
            near(c.nutrientsFor(108.0).kcal, 218.5, 0.1)
        }
        check("your own chapati weight wins over the database's") {
            val c = db.byId("chapati")!!
            near(Units.grams(c, 3.0, "pcs", Portions(pieceG = mapOf("chapati" to 40.0))), 120.0)
        }
        check("1 katori dal = your katori ml x 1.0 g/ml") {
            val d = db.byId("dal")!!
            near(Units.grams(d, 1.0, "katori", p0), 150.0)
            near(Units.grams(d, 1.0, "vati", Portions(katoriMl = 200.0)), 200.0)
            near(d.nutrientsFor(150.0).kcal, 92.89, 0.05)
        }
        check("rice katori uses 0.8 g/ml: 150 ml katori = 120 g") { near(Units.grams(db.byId("rice")!!, 1.0, "katori", p0), 120.0) }
        check("2 tsp ghee = 9.1 g = 79.9 kcal") {
            val g = db.byId("ghee")!!
            val grams = Units.grams(g, 2.0, "tsp", p0)!!
            near(grams, 9.1, 0.01); near(g.nutrientsFor(grams).kcal, 79.9, 0.1)
        }
        check("grams and ml always work; a unit the food has no weight for returns null") {
            val c = db.byId("chapati")!!
            near(Units.grams(c, 75.0, "g", p0), 75.0)
            yes(Units.grams(c, 1.0, "katori", p0) == null, "chapati has no katori")
            yes(Units.grams(c, 1.0, "bowl", p0) == null, "chapati has no bowl")
            near(Units.grams(c, 0.0, "piece", p0), 0.0)
        }
        check("portion settings are clamped to sane values") {
            val p = Portions.fromMap(mapOf("katori_ml" to 5000.0, "day_end_hour" to 12, "piece_g" to mapOf("chapati" to 41.0, "bad" to -3.0)))
            near(p.katoriMl, 150.0); eq(p.dayEndHour, 8); eq(p.pieceG, mapOf("chapati" to 41.0))
        }

        // ---------- day and slot ----------
        check("a 2:30 AM snack counts toward the previous day; 4:00 AM starts the new one") {
            eq(Days.dayOf(ist(2026, 11, 14, 2, 30)), LocalDate.of(2026, 11, 13))
            eq(Days.dayOf(ist(2026, 11, 14, 4, 0)), LocalDate.of(2026, 11, 14))
            eq(Days.dayOf(ist(2026, 11, 14, 23, 59)), LocalDate.of(2026, 11, 14))
            eq(Days.dayOf(ist(2026, 11, 14, 2, 30), dayEndHour = 0), LocalDate.of(2026, 11, 14))
        }
        check("slots follow the clock, including brunch and late") {
            eq(Days.suggestSlot(LocalTime.of(9, 40)), "Breakfast")
            eq(Days.suggestSlot(LocalTime.of(11, 15)), "Brunch")
            eq(Days.suggestSlot(LocalTime.of(14, 10)), "Lunch")
            eq(Days.suggestSlot(LocalTime.of(17, 30)), "Snacks")
            eq(Days.suggestSlot(LocalTime.of(21, 0)), "Dinner")
            eq(Days.suggestSlot(LocalTime.of(23, 30)), "Late")
            eq(Days.suggestSlot(LocalTime.of(1, 0)), "Late")
        }

        // ---------- Gemini: request, reply, meaning ----------
        val sample = """{"items":[
             {"food_id":"chapati","name":"Chapati","qty":3,"unit":"pcs","grams":105,"confidence":0.9,"kcal_100g":300,"protein_100g":9,"carbs_100g":45,"fat_100g":9},
             {"food_id":"bhindi","name":"Bhendi bhaji","qty":1,"unit":"katori","grams":130,"confidence":0.7,"kcal_100g":110,"protein_100g":2,"carbs_100g":8,"fat_100g":8},
             {"food_id":"ghee","name":"Ghee on chapati","qty":3,"unit":"tsp","grams":13,"confidence":0.5,"addon_for":"Chapati","kcal_100g":900,"protein_100g":0,"carbs_100g":0,"fat_100g":100},
             {"food_id":"NONE","name":"Pickle","qty":1,"unit":"tsp","grams":8,"confidence":0.4,"kcal_100g":0,"protein_100g":0,"carbs_100g":0,"fat_100g":0},
             {"food_id":"NONE","name":"Kharvas","qty":2,"unit":"piece","grams":140,"confidence":0.6,"kcal_100g":250,"protein_100g":8,"carbs_100g":35,"fat_100g":9,"fibre_100g":5},
             {"food_id":"dal","name":"Dal","qty":0,"unit":"katori","grams":0,"confidence":0.2,"kcal_100g":60,"protein_100g":4,"carbs_100g":8,"fat_100g":1}
            ],"note":"home lunch"}"""
        check("meal answer: list foods match, a dish not in the list keeps the AI's per-100 g estimate, zero counts are dropped") {
            val a = Gemini.parseMeal(sample, db)
            eq(a.note, "home lunch"); eq(a.items.size, 5)
            eq(a.items[0].foodId, "chapati"); eq(a.items[0].unit, "piece"); near(a.items[0].aiGrams, 105.0)
            eq(a.items[0].estimate, null, "a list food must not carry the AI's own values")
            eq(a.items[2].addonFor, "Chapati")
            eq(a.items[3].foodId, null); eq(a.items[3].seenAs, "Pickle"); eq(a.items[3].estimate, null); eq(a.items[3].kind(db), DraftItem.KIND_NONE)
            eq(a.items[4].kind(db), DraftItem.KIND_ESTIMATE); near(a.items[4].estimate?.kcal, 250.0)
        }
        check("meal answer: confidence clamped, unknown id falls back to an exact name, odd units become grams") {
            val a = Gemini.parseMeal("""```json
                {"items":[{"food_id":"pizza_xl","name":"Varan","qty":1,"unit":"katori","grams":150,"confidence":7,"kcal_100g":60},
                          {"food_id":"NONE","name":"Sol kadhi","qty":1,"unit":"handful","grams":180,"confidence":0.5,"kcal_100g":70,"protein_100g":1,"carbs_100g":5,"fat_100g":5}]}
                ```""", db)
            eq(a.items[0].foodId, "dal"); near(a.items[0].confidence, 1.0)
            eq(a.items[1].unit, "g"); near(a.items[1].qty, 180.0)
        }
        check("request: Gemini 3 asks for low thinking, 2.5 turns thinking off, the photo and schema go along") {
            val r3 = Json.parseObj(Json.write(Gemini.request("gemini-3.8-flash", "p", "QUJD", "image/jpeg", Gemini.mealSchema(), true)))
            val g3 = r3.obj("generationConfig")!!
            eq(g3.obj("thinkingConfig")?.str("thinkingLevel"), "low"); eq(g3.str("responseMimeType"), "application/json")
            eq(g3.obj("responseSchema")?.str("type"), "OBJECT")
            val parts = r3.objs("contents").first().objs("parts")
            eq(parts.size, 2); eq(parts[1].obj("inlineData")?.str("data"), "QUJD")
            val g25 = Json.parseObj(Json.write(Gemini.request("gemini-2.5-flash", "p", null, "image/jpeg", null, true))).obj("generationConfig")!!
            eq(g25.obj("thinkingConfig")?.int("thinkingBudget"), 0); eq(g25.obj("responseSchema"), null)
            eq(g3.dbl("temperature"), null, "Gemini 3 keeps its default temperature"); near(g25.dbl("temperature"), 0.2)
            eq(Gemini.url("gemini-3.8-flash"), "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent")
            eq(Gemini.modelsToTry("gemini-3.5-flash"), listOf("gemini-3.5-flash", "gemini-3.8-flash", "gemini-2.5-flash"))
        }
        check("the meal prompt carries the hint and the whole food list") {
            val pr = Gemini.mealPrompt(db, "ghee roti, 2 katori varan", true)
            yes(pr.contains("ghee roti, 2 katori varan"), "hint"); yes(pr.contains("chapati|Chapati"), "list")
            yes(pr.contains("NONE"), "NONE rule"); yes(!Gemini.mealPrompt(db, "", false).contains("HINT"), "no hint line")
        }
        check("reply: the answer text is read and thinking parts are skipped") {
            val body = """{"candidates":[{"content":{"role":"model","parts":[{"text":"let me look","thought":true},{"text":"{\"items\":[]}"}]},"finishReason":"STOP"}]}"""
            val r = Gemini.parseReply(200, body)
            eq(r.error, null); eq(r.text, "{\"items\":[]}")
        }
        check("reply: errors become plain words, and say whether another model is worth trying") {
            val bad = Gemini.parseReply(400, """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}""").error!!
            yes(bad.keyProblem && !bad.tryNextModel, "bad key"); yes(bad.friendly().contains("key"), bad.friendly())
            val quota = Gemini.parseReply(429, """{"error":{"code":429,"message":"You exceeded your current quota","status":"RESOURCE_EXHAUSTED"}}""").error!!
            yes(quota.tryNextModel && !quota.keyProblem, "quota"); yes(quota.friendly().contains("free limit"), quota.friendly())
            yes(Gemini.parseReply(404, """{"error":{"code":404,"message":"models/x is not found","status":"NOT_FOUND"}}""").error!!.tryNextModel, "404")
            val blocked = Gemini.parseReply(200, """{"promptFeedback":{"blockReason":"SAFETY"}}""").error!!
            yes(blocked.friendly().contains("declined"), blocked.friendly())
            yes(Gemini.parseReply(502, "<html>Bad gateway</html>").error != null, "html")
            yes(Gemini.parseReply(200, """{"candidates":[{"finishReason":"MAX_TOKENS","content":{"parts":[]}}]}""").error!!.friendly().contains("MAX_TOKENS"), "empty")
            yes(Gemini.ApiError(-1, "", "timeout").friendly().contains("internet"), "offline")
        }
        check("label scan: per-100 g values and serving size; anything else is rejected") {
            val l = Gemini.parseLabel("""{"name":"MuscleBlaze Raw Whey","serving_g":33,"kcal_100g":378,"protein_100g":75.8,"carbs_100g":6,"fat_100g":6,"fibre_100g":0}""")!!
            eq(l.name, "MuscleBlaze Raw Whey"); near(l.servingG, 33.0); near(l.per100.protein, 75.8)
            eq(Gemini.parseLabel("""{"name":"NOT_A_LABEL","kcal_100g":0,"protein_100g":0,"carbs_100g":0,"fat_100g":0}"""), null)
            eq(Gemini.parseLabel("""{"name":"x","kcal_100g":5000,"protein_100g":0,"carbs_100g":0,"fat_100g":0}"""), null)
        }
        check("test mode: the photo-only estimate is attached per food") {
            val withHint = Gemini.parseMeal(sample, db)
            val noHint = Gemini.parseMeal("""{"items":[{"food_id":"chapati","name":"Roti","qty":2,"unit":"piece","grams":70,"confidence":0.8,"kcal_100g":300},
                {"food_id":"bhindi","name":"Okra","qty":1,"unit":"bowl","grams":160,"confidence":0.8,"kcal_100g":100}]}""", db)
            val merged = Gemini.withNoHint(withHint, noHint)
            near(merged.items[0].aiGramsNoHint, 70.0); near(merged.items[1].aiGramsNoHint, 160.0)
            eq(merged.items[2].aiGramsNoHint, null)
        }

        // ---------- draft card and confirm ----------
        check("draft: count x unit gives grams; typed grams override; unsupported unit falls back to the model") {
            val d = DraftItem(foodId = "chapati", seenAs = "Chapati", qty = 3.0, unit = "piece", aiGrams = 105.0)
            near(d.grams(db, p0), 108.0); eq(d.gramsSource(db, p0), "units")
            near(d.copy(manualGrams = 99.0).grams(db, p0), 99.0); eq(d.copy(manualGrams = 99.0).gramsSource(db, p0), "typed")
            near(d.copy(unit = "bowl").grams(db, p0), 105.0); eq(d.copy(unit = "bowl").gramsSource(db, p0), "model")
        }
        check("draft: the stepper moves pieces by half and grams by 10, never below zero, and clears typed grams") {
            val d = DraftItem(foodId = "chapati", seenAs = "Chapati", qty = 0.5, unit = "piece", manualGrams = 50.0)
            near(d.stepped(+1.0).qty, 1.0); eq(d.stepped(+1.0).manualGrams, null)
            near(d.stepped(-1.0).stepped(-1.0).qty, 0.0)
            near(d.copy(unit = "g", qty = 100.0).stepped(+1.0).qty, 110.0)
        }
        check("confirm: grams, nutrients, day and the AI's own estimates all land on the item") {
            val a = Gemini.parseMeal(sample, db)
            val at = ist(2026, 11, 14, 14, 10)
            var n = 0
            val meal = Meal.confirm(a.items, db, p0, at, "Lunch", " ghee roti ", null, null, "gemini-3.8-flash", false, 0,
                mealId = "m1", newId = { "r${++n}" })
            eq(meal.day, "2026-11-14"); eq(meal.hint, "ghee roti"); eq(meal.items.size, 5)
            val chap = meal.items[0]
            near(chap.grams, 108.0); near(chap.n.kcal, 218.5, 0.1); near(chap.aiUnitGrams, 108.0); eq(chap.rowId, "r1")
            val bh = meal.items[1]
            near(bh.grams, 105.0, what = "bhindi katori 150 ml x 0.7")
            near(meal.items[2].grams, 13.65, 0.01, "ghee 3 tsp")
            eq(meal.items[3].foodId, null); near(meal.items[3].grams, 8.0); eq(meal.unmatched, 1); near(meal.items[3].n.kcal, 0.0)
            val th = meal.items[4]
            eq(th.kind, DraftItem.KIND_ESTIMATE); eq(th.source, "AI estimate"); near(th.grams, 140.0); near(th.n.kcal, 350.0); near(th.n.protein, 11.2)
            eq(meal.estimated, 1)
            val expected = 218.5 + 110.808 * 1.05 + 878 * 0.1365 + 350.0
            near(meal.total.kcal, expected, 0.2, "meal kcal: estimate counted, unmatched adds nothing")
        }
        check("an AI-estimate item scales with the count, and typed grams win") {
            val d = Gemini.parseMeal(sample, db).items[4]
            near(d.copy(qty = 3.0).grams(db, p0), 210.0); eq(d.gramsSource(db, p0), "model")
            near(d.copy(manualGrams = 100.0).nutrients(db, p0)?.kcal, 250.0)
            near(d.copy(unit = "g", qty = 90.0).grams(db, p0), 90.0)
        }
        check("quick add: your totals are kept as typed, no grams; an empty one is dropped") {
            val q = DraftItem.quick("Office thali", Nutrients(850.0, 28.0, 100.0, 35.0, 8.0))
            val meal = Meal.confirm(listOf(q, DraftItem.quick("", Nutrients())), db, p0, ist(2026, 11, 14, 13, 0), "Lunch", "", null, null, "", false, 0)
            eq(meal.items.size, 1); eq(meal.items[0].kind, DraftItem.KIND_QUICK); near(meal.total.kcal, 850.0); near(meal.items[0].grams, 0.0)
            eq(meal.sheetRows("v", "a", "t")[0]["food_id"], "QUICK_ADD"); eq(meal.sheetRows("v", "a", "t")[0]["source"], "Quick add")
            eq(meal.summary(), "Office thali")
        }
        check("logging for an earlier day uses that date") {
            val d = listOf(DraftItem(foodId = "poha", seenAs = "Poha", qty = 1.0, unit = "katori"))
            eq(Meal.confirm(d, db, p0, ist(2026, 11, 14, 9, 0), "Breakfast", "", null, null, "", false, 0, day = LocalDate.of(2026, 11, 12)).day, "2026-11-12")
        }
        check("confirm: a zero-gram line is dropped") {
            val d = listOf(DraftItem(foodId = "dal", seenAs = "Dal", qty = 0.0, unit = "katori"))
            eq(Meal.confirm(d, db, p0, 0L, "Lunch", "", null, null, "", false, 0).items.size, 0)
        }
        check("sheet rows carry exactly the Log columns, in order") {
            val a = Gemini.parseMeal(sample, db)
            val meal = Meal.confirm(a.items, db, p0, ist(2026, 11, 14, 14, 10), "Lunch", "", null, null, "m", false, 0)
            for (r in meal.sheetRows("2026.11a", "0.1.0", "2026-11-14 14:10")) eq(r.keys.toList(), Meal.LOG_COLUMNS)
            eq(meal.sheetRows("v", "a", "t")[3]["food_id"], "UNMATCHED")
            eq(meal.sheetRows("v", "a", "t")[4]["food_id"], "AI_ESTIMATE")
        }
        check("edit: a logged meal goes back to the draft card and confirms to the same numbers") {
            val a = Gemini.parseMeal(sample, db)
            val meal = Meal.confirm(a.items, db, p0, ist(2026, 11, 14, 14, 10), "Lunch", "", null, null, "m", false, 0)
            val again = Meal.confirm(meal.items.map { it.toDraft(keepAi = true) }, db, p0, meal.loggedAt, meal.slot, meal.hint, null, null, "m", false, 0)
            near(again.total.kcal, meal.total.kcal, 0.01); eq(again.items.map { it.itemId }, meal.items.map { it.itemId })
            eq(again.items.map { it.aiGrams }, meal.items.map { it.aiGrams })
        }
        check("favourite: saved from a meal, logs again with the same food and amounts, no AI fields") {
            val a = Gemini.parseMeal(sample, db)
            val meal = Meal.confirm(a.items, db, p0, ist(2026, 11, 14, 14, 10), "Lunch", "", null, null, "m", false, 0)
            val fav = Favourite.of(meal, "Usual lunch")
            val back = Favourite.fromMap(Json.parseObj(Json.write(fav.toMap())))
            eq(back.name, "Usual lunch"); eq(back.items.size, meal.items.size)
            val again = Meal.confirm(back.items, db, p0, ist(2026, 11, 15, 13, 0), "Lunch", "", null, null, "", false, 0)
            near(again.total.kcal, meal.total.kcal, 0.01); yes(again.items.all { it.aiGrams == null && it.aiFoodId == null }, "AI fields")
            yes(again.items.map { it.rowId }.intersect(meal.items.map { it.rowId }.toSet()).isEmpty(), "new row ids")
            eq(back.items[4].unit, "g", "an estimate logs again by grams")
        }
        check("a meal whose food was removed from the list still adds up when edited") {
            val whey = Food.fromLabel("my_whey", "Whey", Nutrients(378.0, 75.8, 6.0, 6.0, 0.0), scoopG = 33.0)
            val local = FoodDb(db.version, 150.0, db.foods + whey)
            val meal = Meal.confirm(listOf(DraftItem(foodId = "my_whey", seenAs = "Whey", qty = 1.0, unit = "scoop")), local, p0, 0L, "Snacks", "", null, null, "", false, 0)
            near(meal.total.kcal, 124.74, 0.01)
            local.remove("my_whey")
            val again = Meal.confirm(meal.items.map { it.toDraft(keepAi = true) }, local, p0, 0L, "Snacks", "", null, null, "", false, 0)
            near(again.total.kcal, 124.74, 0.01)
        }

        // ---------- accuracy ----------
        fun item(food: String, grams: Double, weighed: Double, ai: Double?, noHint: Double? = null, aiFood: String? = food): LoggedItem {
            val f = db.byId(food)!!
            return LoggedItem("r$food$grams", "i$food$grams", food, f.name, f.source, 1.0, "g", aiFood, 1.0, ai, noHint, if (ai == null) null else grams,
                grams, "units", weighed, f.nutrientsFor(grams), f.per100, 0.8, null)
        }
        check("median: odd, even and empty") {
            near(Accuracy.median(listOf(3.0, 1.0, 2.0)), 2.0); near(Accuracy.median(listOf(4.0, 1.0, 2.0, 3.0)), 2.5)
            eq(Accuracy.median(emptyList()), null)
        }
        check("accuracy: two-item meal error is worked out on kcal, not grams") {
            val m = Meal("m1", 0L, "2026-11-14", "Lunch", "", listOf(item("chapati", 108.0, 100.0, 90.0), item("dal", 150.0, 200.0, 180.0)), testMode = true)
            val r = Accuracy.report(listOf(m))
            val c = r.confirmed
            // est 2.02311*108 + 0.61928*150 = 311.39; truth 202.311 + 123.856 = 326.17; |diff| / truth = 4.53%
            near(c.mealKcalMedian, 0.0453, 0.0005)
            // items: chapati +8%, dal -25% -> median of |8%|, |25%| = 16.5%
            near(c.itemMedian, 0.165, 0.0005); eq(c.items, 2); eq(r.testMeals, 1); eq(r.identified, 1)
            yes(!r.passes, "one meal must not pass the 20-meal test")
        }
        check("accuracy: the photo-only method is skipped on meals where it never ran") {
            val m = Meal("m1", 0L, "d", "Lunch", "", listOf(item("chapati", 108.0, 100.0, 90.0), item("dal", 150.0, 200.0, 180.0)), testMode = true)
            val photo = Accuracy.report(listOf(m)).stats.first { it.method == Accuracy.Method.PHOTO }
            eq(photo.meals, 0); eq(photo.items, 0)
        }
        check("accuracy: a food the AI missed (you added it) counts as 0 g for the AI, not as a skipped item") {
            val chaas = item("chaas", 170.0, 170.0, null, aiFood = null)
            val m = Meal("m1", 0L, "d", "Lunch", "", listOf(item("chapati", 100.0, 100.0, 100.0, noHint = 80.0), chaas), testMode = true)
            val r = Accuracy.report(listOf(m))
            val hint = r.stats.first { it.method == Accuracy.Method.PHOTO_HINT }
            // est 2.02311 x 100 = 202.31; truth 202.31 + 0.18845 x 170 = 234.35; error 32.04 / 234.35 = 13.67%
            near(hint.mealKcalMedian, 0.1367, 0.0005); eq(hint.items, 2)
            val photo = r.stats.first { it.method == Accuracy.Method.PHOTO }
            // est 2.02311 x 80 = 161.85; error (234.35 - 161.85) / 234.35 = 30.94%
            near(photo.mealKcalMedian, 0.3094, 0.0005)
            near(r.confirmed.mealKcalMedian, 0.0)
        }
        check("accuracy: a swapped food or a deleted AI item counts as not identified") {
            val ok = Meal("a", 0L, "d", "Lunch", "", listOf(item("chapati", 100.0, 100.0, 100.0)), testMode = true)
            val swapped = ok.copy(mealId = "b", items = listOf(item("chapati", 100.0, 100.0, 100.0, aiFood = "thepla")))
            val deleted = ok.copy(mealId = "c", aiItemsDeleted = 1)
            eq(Accuracy.report(listOf(ok, swapped, deleted)).identified, 1)
        }
        check("accuracy: 20 good meals pass; worst foods are ranked by the model's error") {
            val meals = (1..20).map { i ->
                Meal("m$i", 0L, "2026-11-${10 + i % 5}", "Lunch", "", listOf(item("chapati", 105.0, 100.0, 110.0), item("rice", 190.0, 200.0, 140.0)), testMode = true)
            }
            val r = Accuracy.report(meals)
            yes(r.passes, "should pass: ${r.confirmed}")
            eq(r.worstFoods.first().foodId, "rice"); near(r.worstFoods.first().bias, -0.30, 0.001)
            yes(meals.filter { !it.testMode }.isEmpty(), "")
            eq(Accuracy.report(meals.map { it.copy(testMode = false) }).testMeals, 0)
        }
        check("accuracy: percentages print as whole numbers") { eq(Accuracy.pct(0.204), "20%"); eq(Accuracy.pct(null), "-") }

        // ---------- stored data ----------
        check("app data survives a save and load unchanged") {
            val a = Gemini.parseMeal(sample, db)
            val meal = Meal.confirm(a.items, db, p0, ist(2026, 11, 14, 14, 10), "Lunch", "ghee roti", "/p/1.jpg", null, "m", true, 1)
            val data = AppData(
                Settings("https://script.google.com/macros/s/x/exec", "t".repeat(32), Portions(160.0, mapOf("chapati" to 40.0)), true,
                    geminiKeyEnc = "abc==", model = "gemini-3.5-flash"),
                listOf(meal), listOf(DayNote("2026-11-14", "Gym", 84.6)),
                listOf(Food.fromLabel("whey", "MuscleBlaze whey", Nutrients(390.0, 75.0, 10.0, 5.0, 0.0), scoopG = 35.0)),
                listOf(Favourite.of(meal, "Lunch")), mapOf("r1" to "deleted"), SyncInfo(5L, false, "no internet"), listOf("chapati"),
            )
            eq(AppData.parse(data.toJson()), data)
        }
        check("data saved by the first version still loads") {
            val v1 = """{"v":1,"settings":{"endpoint":"https://x","token":"tttttttttttttttttttt","test_mode":false},
                "meals":[{"meal_id":"m1","logged_at":1,"day":"2026-11-20","slot":"Lunch","hint":"","synced":true,
                  "items":[{"row_id":"r1","item_id":"i1","food_id":"chapati","name":"Chapati","source":"INDB ASC096","qty":2,"unit":"piece",
                    "grams":72,"grams_source":"units","kcal":145.7,"protein_g":5,"carbs_g":20,"fat_g":5,"fibre_g":2,"per100":[202.3,7,28,7,3],"confidence":0.9,"status":"active"},
                    {"row_id":"r2","item_id":"i2","name":"Pickle","source":"","qty":1,"unit":"tsp","grams":8,"kcal":0,"protein_g":0,"carbs_g":0,"fat_g":0,"fibre_g":0,"confidence":0.4}]}],
                "days":[],"custom_foods":[]}"""
            val d = AppData.parse(v1)
            eq(d.meals.size, 1); eq(d.meals[0].items[0].kind, DraftItem.KIND_FOOD); eq(d.meals[0].items[1].kind, DraftItem.KIND_NONE)
            eq(d.settings.model, Gemini.MODELS.first()); eq(d.settings.hasGeminiKey, false); eq(d.favourites, emptyList<Favourite>())
            near(d.totalOn("2026-11-20").kcal, 145.7)
        }
        check("edit or delete after sending marks the old rows in the Sheet; before sending, nothing to mark") {
            val m = Meal("m1", 0L, "d", "Lunch", "", listOf(item("chapati", 108.0, 0.0, null)))
            val sent = AppData().addMeal(m).markSynced(listOf("m1"))
            val edited = sent.replaceMeal(sent.meal("m1")!!, m.copy(items = listOf(item("chapati", 72.0, 0.0, null))))
            eq(edited.pendingStatus, mapOf("rchapati108.0" to "replaced")); eq(edited.pendingMeals.size, 1)
            eq(sent.deleteMeal(sent.meal("m1")!!).pendingStatus, mapOf("rchapati108.0" to "deleted"))
            val notSent = AppData().addMeal(m)
            eq(notSent.deleteMeal(m).pendingStatus, emptyMap<String, String>()); eq(notSent.deleteMeal(m).meals.size, 0)
            eq(edited.markStatusSynced(listOf("rchapati108.0")).pendingStatus, emptyMap<String, String>())
        }
        check("a meal edited or deleted while it was being sent: the rows that went out get marked") {
            val m = Meal("m1", 0L, "d", "Lunch", "", listOf(item("chapati", 108.0, 0.0, null)))
            val m2 = Meal("m2", 0L, "d", "Dinner", "", listOf(item("dal", 150.0, 0.0, null)))
            val start = AppData().addMeal(m).addMeal(m2)
            val sent = mapOf("m1" to setOf("rchapati108.0"), "m2" to setOf("rdal150.0"))
            // while sending: m1 edited (new rows), m2 deleted
            val during = start.replaceMeal(m, m.copy(items = listOf(item("chapati", 72.0, 0.0, null)))).deleteMeal(m2)
            val after = during.markSent(sent)
            eq(after.pendingMeals.map { it.mealId }, listOf("m1"), "the edited meal still needs sending")
            eq(after.pendingStatus, mapOf("rchapati108.0" to "replaced", "rdal150.0" to "deleted"))
            val plain = start.markSent(sent)
            eq(plain.pendingMeals.size, 0); eq(plain.pendingStatus, emptyMap<String, String>())
        }
        check("pending meals: saved first, marked sent once, marking twice is harmless") {
            val m = Meal("m1", 0L, "d", "Lunch", "", emptyList())
            var d = AppData().addMeal(m).addMeal(m.copy(mealId = "m2"))
            eq(d.pendingMeals.size, 2)
            d = d.markSynced(listOf("m1"), mapOf("m1" to "https://drive/x")).markSynced(listOf("m1"))
            eq(d.pendingMeals.map { it.mealId }, listOf("m2")); eq(d.meals.first { it.mealId == "m1" }.photoUrl, "https://drive/x")
        }
        check("day notes: type and weight are kept together and re-sent after a change") {
            var d = AppData().setDay("2026-11-14", dayType = "Gym").markDaysSynced(listOf("2026-11-14"))
            eq(d.pendingDays.size, 0)
            d = d.setDay("2026-11-14", weightKg = 84.2)
            eq(d.dayNote("2026-11-14"), DayNote("2026-11-14", "Gym", 84.2, false))
        }
        check("settings: only an https endpoint with a long token counts as connected; 'demo' is demo") {
            yes(!Settings().connected, "empty")
            yes(!Settings("http://x", "t".repeat(32)).connected, "http")
            yes(!Settings("https://x", "short").connected, "short token")
            yes(Settings("https://x", "t".repeat(32)).connected, "good")
            yes(Settings("demo").demo, "demo")
        }
        check("custom label food: per-100 g values and scoop weight") {
            val w = Food.fromLabel("whey", "Whey", Nutrients(390.0, 75.0, 10.0, 5.0, 0.0), scoopG = 35.0)
            near(Units.grams(w, 1.0, "scoop", p0), 35.0); near(w.nutrientsFor(35.0).protein, 26.25)
            eq(w.unitChoices(), listOf("scoop", "g"))
        }
        check("week stats: averages over logged days only, gym vs rest, weight change") {
            fun quick(day: String, kcal: Double, protein: Double, slot: String = "Lunch") =
                Meal.confirm(listOf(DraftItem.quick("Food $kcal", Nutrients(kcal, protein, 0.0, 0.0, 0.0))), db, p0, 0L, slot, "", null, null, "", false, 0,
                    day = LocalDate.parse(day))
            val data = AppData()
                .addMeal(quick("2026-11-23", 1200.0, 90.0)).addMeal(quick("2026-11-23", 800.0, 60.0, "Dinner"))
                .addMeal(quick("2026-11-24", 2500.0, 120.0))
                .setDay("2026-11-23", dayType = "Gym", weightKg = 84.6).setDay("2026-11-24", dayType = "Rest").setDay("2026-11-25", weightKg = 84.2)
            val st = Stats.range(data, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 25))
            eq(st.days.size, 3); eq(st.loggedDays, 2); near(st.avg?.kcal, 2250.0); near(st.avg?.protein, 135.0)
            near(st.gymAvgKcal, 2000.0); near(st.restAvgKcal, 2500.0); eq(st.kcalOnTarget, 1); eq(st.proteinOnTarget, 0)
            near(st.weightChange, -0.4, 0.001); near(st.proteinBySlot["Dinner"], 30.0)
            eq(st.topKcal.first().first, "Food 2500.0")
            eq(data.weightOnOrBefore("2026-11-24"), "2026-11-23" to 84.6)
        }
        check("CSV export: one row per food, commas quoted; the Claude prompt carries targets and the data") {
            val meal = Meal.confirm(listOf(DraftItem.quick("Thali, restaurant", Nutrients(900.0, 30.0, 110.0, 35.0, 9.0))), db, p0, ist(2026, 11, 23, 13, 5),
                "Lunch", "", null, null, "", false, 0)
            val data = AppData().addMeal(meal).setDay("2026-11-23", dayType = "Gym")
            val csv = Export.csv(data, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 23)) { "13:05" }
            val lines = csv.trim().lines()
            eq(lines[0], Export.CSV_COLUMNS.joinToString(",")); eq(lines.size, 2)
            eq(lines[1], "2026-11-23,Gym,,Lunch,13:05,\"Thali, restaurant\",1,serving,,900,30,110,35,9,Quick add,1")
            val pr = Export.claudePrompt(data, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29)) { "13:05" }
            yes(pr.contains("2300 kcal and 175 g protein"), "targets"); yes(pr.contains("1 of 7 days"), "coverage"); yes(pr.contains(lines[1]), "data")
        }
        check("JSON: quotes, newlines and unicode survive") {
            val s = "katori \"vati\"\nघी ₹"
            eq((Json.parse(Json.write(mapOf("s" to s))) as Map<*, *>)["s"], s)
        }
        // ---------- 0.3: body, coach, typed meals, barcode, reminders ----------
        val d0 = LocalDate.of(2026, 12, 23)   // a Wednesday
        fun quickMeal(day: LocalDate, kcal: Double, protein: Double, slot: String = "Lunch") =
            Meal.confirm(listOf(DraftItem.quick("Food", Nutrients(kcal, protein, 0.0, 0.0, 0.0))), db, p0, ist(day.year, day.monthValue, day.dayOfMonth, 13, 0), slot, "", null, null, "", false, 0, day = day)
        fun listMeal(day: LocalDate, id: String, qty: Double, unit: String) =
            Meal.confirm(listOf(DraftItem(foodId = id, seenAs = id, qty = qty, unit = unit)), db, p0, ist(day.year, day.monthValue, day.dayOfMonth, 13, 0), "Lunch", "", null, null, "", false, 0, day = day)

        check("local dishes: a bhakri is its flour, misal pav its parts; paneer, whey and eggs carry sane values") {
            // 60 g jowar flour x 334 kcal = 200.4 kcal in one 90 g bhakri
            near(db.byId("jowar_bhakri")!!.nutrientsFor(90.0).kcal, 200.4, 0.2)
            // vada pav: potato 42 + besan 59.2 + oil 89.9 + pav 98.6 + peanut 23.6 = 313.3
            near(db.byId("vada_pav")!!.nutrientsFor(135.0).kcal, 313.3, 0.3)
            for ((n, id) in listOf("paneer" to "paneer", "misal pav" to "misal_pav", "whey" to "whey", "pithle" to "pithla", "tofu" to "tofu", "bhakri" to "jowar_bhakri", "misal" to "misal")) eq(db.exact(n)?.id, id, n)
            eq(db.byId("egg_boiled")!!.micros["vita_ug"], 149.0)
            yes(db.foods.count { it.micros.isEmpty() } <= 12, "foods without vitamins: ${db.foods.count { it.micros.isEmpty() }}")
        }
        check("no two foods claim the same everyday name") {
            val seen = HashMap<String, String>()
            for (f in db.foods.take(110)) for (a in (f.aliases + f.name).map(FoodDb::norm).distinct()) { yes(seen[a] == null, "'$a' on ${seen[a]} and ${f.id}"); seen[a] = f.id }
        }
        check("day notes: old files load, new fields survive, water does not wipe weight, unchanged edits stay sent") {
            val old = AppData.parse("""{"v":2,"days":[{"day":"2026-12-20","day_type":"Gym","weight_kg":84.6,"synced":true}],"meals":[]}""")
            eq(old.dayNote("2026-12-20")!!.waterMl, 0); eq(old.settings.vegDays, setOf(1, 4)); near(old.settings.carbsTarget, 253.75)
            val a = old.editDay("2026-12-20") { it.copy(waterMl = 750, body = mapOf("body_fat_pct" to 24.1), taken = listOf("Creatine"), trained = listOf("Legs"), watch = mapOf("steps" to 8000.0, "sleep_min" to 432.0), photo = "x.jpg") }
            val b = AppData.parse(a.toJson()).dayNote("2026-12-20")!!
            eq(b, a.dayNote("2026-12-20")); near(b.weightKg, 84.6); eq(b.synced, false)
            eq(a.setDay("2026-12-20", weightKg = 84.0).dayNote("2026-12-20")!!.waterMl, 750)
            yes(old.editDay("2026-12-20") { it }.dayNote("2026-12-20")!!.synced, "no change, no resend")
            val r = b.sheetRow()
            eq(r["water_ml"], 750); eq(r["sleep_h"], 7.2); eq(r["trained"], "Legs"); yes("photo" !in r, "photo must stay on the phone")
            eq(DayNote.SHEET_COLUMNS.filter { it != "notes" }.toSet(), r.keys, "sheet columns")
        }
        check("a glass of water added while the day is being sent stays waiting") {
            val a = AppData().editDay("2026-12-20") { it.copy(waterMl = 250) }
            val sent = a.pendingDays
            val b = a.editDay("2026-12-20") { it.copy(waterMl = 500) }
            eq(b.markDaysSent(sent).pendingDays.size, 1); eq(a.markDaysSent(sent).pendingDays.size, 0)
            eq(a.markDaysSent(sent).onScriptVersion(3).pendingDays.size, 1); eq(a.markDaysSent(sent).onScriptVersion(2).pendingDays.size, 0)
            eq(a.onScriptVersion(3).markDaysSent(a.pendingDays).onScriptVersion(3).pendingDays.size, 0)
        }
        check("backup: no key or token inside; restoring keeps this phone's own") {
            val a = AppData(settings = Settings("https://x", "t".repeat(32), geminiKeyEnc = "SECRET")).addMeal(quickMeal(d0, 500.0, 30.0))
            val j = a.backupJson()
            yes("SECRET" !in j && "tttt" !in j, "secrets in the backup")
            val r = AppData(settings = Settings(geminiKeyEnc = "MINE", token = "u".repeat(32))).restoredFrom(j)
            eq(r.meals.size, 1); eq(r.settings.geminiKeyEnc, "MINE"); eq(r.settings.token, "u".repeat(32)); eq(r.settings.endpoint, "https://x")
            yes(runCatching { AppData().restoredFrom("{\"a\":1}") }.isFailure, "not a backup")
        }
        check("weight trend smooths, slope is exact on a straight line") {
            val w = (0L..28L step 7).map { d0.minusDays(28 - it) to 85.0 - 0.1 * it }
            near(Body.slope(w), -0.1, 1e-9)
            val t = Body.trend(listOf(d0.minusDays(1) to 80.0, d0 to 82.0))
            // one day, tau 7: moves 1 - e^(-1/7) = 13.3% of the 2 kg
            near(t[1].trend, 80.266, 0.001)
        }
        check("maintenance: 2,000 eaten while losing 0.5 kg a week means about 2,550 burnt") {
            var a = AppData()
            for (i in 1L..28L) a = a.addMeal(quickMeal(d0.minusDays(i), 2000.0, 120.0))
            for (i in 0L..28L step 7) a = a.setDay(d0.minusDays(i).toString(), weightKg = 84.0 + 0.5 * i / 7)
            val e = Body.energy(a, d0) as Energy.Ready
            // 0.5 kg x 7700 / 7 days = 550 a day more than the 2,000 eaten
            eq(e.maintenance, 2550); near(e.kgPerWeek, -0.5, 0.001); eq(e.readings, 5); eq(e.loggedDays, 28)
            eq(Body.suggestedTarget(2550, 84.0, 76.0), 2000)
            eq(Body.suggestedTarget(1700, 84.0, 76.0), 1500, "never under 1,500")
            eq(Body.suggestedTarget(2550, 76.2, 76.0), 2550)
            near(Body.weeksToGoal(84.0, 76.0, -0.5), 16.0); eq(Body.weeksToGoal(84.0, 76.0, 0.3), null)
            // 84 kg with a BMR of 1,750 uses at least 2,100 sitting around: less means unlogged meals
            eq(Body.looksUnderlogged(2050, 84.0, 1750.0), true); eq(Body.looksUnderlogged(2550, 84.0, 1750.0), false); eq(Body.looksUnderlogged(2100, 84.0, null), true)
            // half-logged days do not count as eating little
            val half = a.copy(meals = a.meals.mapIndexed { i, m -> if (i < 20) quickMeal(LocalDate.parse(m.day), 400.0, 10.0) else m })
            val n = Body.energy(half, d0) as Energy.NotYet
            eq(n.missing, listOf("2 more fully logged days"))
            eq((Body.energy(AppData(), d0) as Energy.NotYet).missing.size, 3)
        }
        check("watch data: fills gaps, never overwrites your own entries, marks gym days") {
            val a = AppData().setDay(d0.toString(), dayType = "Rest", weightKg = 84.6)
            val day = WatchDay(mapOf("steps" to 9000.0, "sleep_min" to 0.0, "junk" to 5.0), gym = true, weightKg = 80.0, bodyFatPct = 24.0)
            val b = Body.mergeWatch(a, mapOf(d0 to day, d0.minusDays(1) to day))
            eq(b.dayNote(d0.toString())!!.dayType, "Rest"); near(b.dayNote(d0.toString())!!.weightKg, 84.6)
            eq(b.dayNote(d0.toString())!!.watch, mapOf("steps" to 9000.0))
            eq(b.dayNote(d0.minusDays(1).toString())!!.dayType, "Gym"); near(b.dayNote(d0.minusDays(1).toString())!!.weightKg, 80.0)
            eq(Body.gymDays(b, LocalDate.of(2026, 12, 21)), 1)
        }
        check("scale screenshot: numbers read, impossible ones dropped, not a scale = nothing") {
            val r = Gemini.parseScale("""{"weight_kg":84.63,"body_fat_pct":24.1,"muscle_kg":60.9,"visceral_fat":11,"bmr_kcal":1752,"body_water_pct":950,"date":"2026-12-20"}""", d0)!!
            near(r.weightKg, 84.6); eq(r.body, mapOf("body_fat_pct" to 24.1, "muscle_kg" to 60.9, "visceral_fat" to 11.0, "bmr_kcal" to 1752.0)); eq(r.date, LocalDate.of(2026, 12, 20))
            eq(Gemini.parseScale("""{"weight_kg":84.6,"date":"2027-01-05"}""", d0)!!.date, null, "future date")
            eq(Gemini.parseScale("""{"weight_kg":0}""", d0), null)
            eq(Gemini.parseScale("""{"weight_kg":60,"muscle_kg":80}""", d0)!!.body, emptyMap<String, Double>(), "more muscle than weight")
        }
        check("typed meals: plain ones read on the phone, anything unsure goes to the AI") {
            fun r(s: String) = TextParse.parse(s, db)?.map { Triple(it.foodId, it.qty, it.unit) }
            eq(r("3 chapati, 1 katori varan"), listOf(Triple("chapati", 3.0, "piece"), Triple("dal", 1.0, "katori")))
            eq(r("2 eggs and 200g paneer"), listOf(Triple("egg_boiled", 2.0, "piece"), Triple("paneer", 200.0, "g")))
            eq(r("don bhakri, ardha katori pithla"), listOf(Triple("jowar_bhakri", 2.0, "piece"), Triple("pithla", 0.5, "katori")))
            eq(r("chapati 2"), listOf(Triple("chapati", 2.0, "piece"))); eq(r("paneer 150 g"), listOf(Triple("paneer", 150.0, "g")))
            eq(r("one scoop whey + 1 glass milk"), listOf(Triple("whey", 1.0, "scoop"), Triple("milk", 1.0, "glass")))
            eq(r("1 1/2 katori rice"), listOf(Triple("rice", 1.5, "katori"))); eq(r("misal pav"), listOf(Triple("misal_pav", 1.0, "plate")))
            eq(r("ghee roti, 3 chapati"), null, "ghee roti needs the AI"); eq(r("some leftover curry from office"), null); eq(r("2 scoops rice"), null, "no such unit for rice"); eq(r(""), null)
        }
        check("barcode: Open Food Facts product to values per 100 g") {
            val ok = """{"status":1,"product":{"product_name":"Peanut Butter Crunchy","brands":"Pintola, X","serving_quantity":"32","nutriments":{"energy-kcal_100g":628,"proteins_100g":30,"carbohydrates_100g":"17.5","fat_100g":49,"fiber_100g":6}}}"""
            val r = Barcode.parse(ok)!!
            eq(r.name, "Pintola Peanut Butter Crunchy"); near(r.per100.carbs, 17.5); near(r.servingG, 32.0)
            near(Barcode.parse("""{"product":{"product_name":"X","nutriments":{"energy_100g":1674,"proteins_100g":8}}}""")!!.per100.kcal, 400.1)
            eq(Barcode.parse("""{"status":0,"status_verbose":"product not found"}"""), null); eq(Barcode.parse("<html>"), null)
            eq(Barcode.clean(" 8901-030 "), null); eq(Barcode.clean("8901030865278"), "8901030865278")
            val f = Food.fromLabel("b", "B", r.per100, servingG = 32.0, barcode = "8901030865278", source = "Open Food Facts")
            val g = Food.fromMap(Json.parseObj(Json.write(f.toMap())))
            eq(g, f); eq(g.unitChoices(), listOf("serving", "g")); near(Units.grams(g, 2.0, "serving", p0), 64.0)
        }
        check("what to eat next: fits the kcal left, vegetarian on Monday and Thursday, stops when protein is done") {
            val wed = AppData().addMeal(quickMeal(d0, 1700.0, 90.0))
            val s = Coach.next(wed, db, d0)
            eq(s.size, 4); yes(s.all { it.n.kcal <= 600 && it.n.protein >= 6 }, "$s"); yes(s.any { it.food.group != "veg" }, "chicken or egg on a Wednesday: ${s.map { it.food.id }}")
            val thu = d0.plusDays(1)
            val v = Coach.next(AppData().addMeal(quickMeal(thu, 1700.0, 90.0)), db, thu)
            yes(v.size == 4 && v.all { it.food.group == "veg" }, "Thursday: ${v.map { it.food.id }}")
            eq(Coach.next(AppData().addMeal(quickMeal(d0, 1700.0, 172.0)), db, d0), emptyList<Portion>()); eq(Coach.next(AppData().addMeal(quickMeal(d0, 2290.0, 90.0)), db, d0), emptyList<Portion>())
            println("      suggestions Wed: ${s.map { it.text() }}  Thu: ${v.map { it.text() }}")
        }
        check("vitamins: added up from the foods, averaged over logged days, with how much is known") {
            // milk 1 glass = 250 g x 113 mg per 100 g = 282.5 mg calcium; quick adds have no vitamin data
            val a = AppData().addMeal(listMeal(d0, "milk", 1.0, "glass")).addMeal(quickMeal(d0.minusDays(1), 152.5, 5.0))
            val r = Coach.micros(a, db, d0.minusDays(6), d0)!!
            eq(r.days, 2); near(r.lines.first { it.m.key == "calcium_mg" }.avg, 141.25); near(r.coverage, 0.5, 0.001)
            eq(Coach.micros(AppData(), db, d0, d0), null)
            println("      sources: " + Coach.MICROS.joinToString("; ") { m -> m.label + ": " + Coach.sources(m.key, a, db).joinToString { it.first.text() } })
        }
        check("streak and usual meals") {
            var a = AppData()
            for (i in 1L..3L) a = a.addMeal(quickMeal(d0.minusDays(i), 500.0, 20.0))
            eq(Coach.streak(a, d0), 3); eq(Coach.streak(a.addMeal(quickMeal(d0, 1.0, 1.0)), d0), 4); eq(Coach.streak(a, d0.plusDays(3)), 0)
            val poha = listMeal(d0, "poha", 1.0, "katori").copy(slot = "Breakfast")
            eq(Coach.usual(a.meals + poha, "Breakfast").first().items[0].foodId, "poha"); eq(Coach.usual(a.meals + poha, "Lunch").size, 2)
        }
        check("reminders: next times, Sunday weigh-in, silent when already logged") {
            val s = Settings(remind = true)
            val now = ist(2026, 12, 23, 16, 0)
            val n = Reminders.next(s, now)
            eq(n[Reminders.Kind.LUNCH], ist(2026, 12, 24, 15, 30)); eq(n[Reminders.Kind.DINNER], ist(2026, 12, 23, 23, 15)); eq(n[Reminders.Kind.WEIGH], ist(2026, 12, 27, 9, 0))
            eq(Reminders.next(Settings(), now).size, 0); eq(Reminders.time("25:00"), null)
            val a = AppData().addMeal(quickMeal(d0, 900.0, 40.0))
            eq(Reminders.text(Reminders.Kind.LUNCH, a, d0), null)
            eq(Reminders.text(Reminders.Kind.DINNER, a, d0)!!.second, "1,400 kcal left, 135 g protein to go.")
            yes(Reminders.text(Reminders.Kind.WEIGH, a, d0) != null, "never weighed"); eq(Reminders.text(Reminders.Kind.WEIGH, a.setDay(d0.toString(), weightKg = 84.0), d0), null)
        }
        check("Claude export has the days table with only the columns that are used") {
            val a = AppData().addMeal(quickMeal(d0, 900.0, 40.0)).editDay(d0.toString()) { it.copy(waterMl = 2000, weightKg = 84.6) }
            eq(Export.daysCsv(a, d0, d0), "day,weight_kg,water_ml\n2026-12-23,84.6,2000")
            yes(Export.claudePrompt(a, d0, d0) { "13:00" }.contains("no non-veg on Monday and Thursday"), "veg days")
        }
        return count to failures.toList()
    }
}

fun main() {
    val (n, f) = Checks.runAll()
    f.forEach { println("FAIL  ${it.name}\n      ${it.why}") }
    println("${n - f.size}/$n checks passed")
    if (f.isNotEmpty()) kotlin.system.exitProcess(1)
}
