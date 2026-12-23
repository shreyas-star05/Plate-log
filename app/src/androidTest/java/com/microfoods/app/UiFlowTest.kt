package com.microfoods.app

import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.microfoods.core.Days
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runners.MethodSorters
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * Walks every flow on an emulator against apps-script/test/server.js on the computer running the emulator
 * (10.0.2.2): the REAL Sheet script on in-memory Sheets, and a fake Gemini that answers in Gemini's format and
 * refuses the first meal on gemini-3.8-flash with a quota error. Expected numbers are worked out by hand from
 * data/foods.json (see comments).
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class UiFlowTest {
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val inst get() = InstrumentationRegistry.getInstrumentation()

    /** A screenshot of whatever was on screen when a test failed. */
    @get:Rule(order = 2) val onFail = object : TestWatcher() {
        override fun failed(e: Throwable?, d: Description) { runCatching { shot("fail-" + d.methodName) } }
    }

    @Before
    fun pointAtLocalServer() {
        GeminiClient.base = "$HOST/v1beta/models/"
        Backend.allowHttp = true
        OpenFoodFacts.base = HOST
    }

    // ------------------------------------------------------------------ helpers

    private fun dismissMessage() {
        repeat(3) { runCatching { rule.onAllNodesWithContentDescription("Dismiss")[0].performClick() } }
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Dismiss").fetchSemanticsNodes().isEmpty() }
    }

    private fun hideKeyboard() { runCatching { Espresso.closeSoftKeyboard() }; settle(500) }

    /** Presses a button through its click action: immune to the layout moving while the keyboard closes. */
    private fun press(t: String) {
        runCatching { tag(t).performScrollTo() }
        settle(200)
        tag(t).performSemanticsAction(SemanticsActions.OnClick)
        settle(200)
    }
    private fun settle(ms: Long = 600) { rule.waitForIdle(); Thread.sleep(ms); rule.waitForIdle() }

    private fun shot(name: String) {
        settle()
        runCatching { UiDevice.getInstance(inst).findObject(By.text("Wait"))?.click() }
        val bmp = inst.uiAutomation.takeScreenshot() ?: return
        val dir = File(inst.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tag(t: String) = rule.onNodeWithTag(t)
    private fun has(t: String) = rule.onAllNodesWithTag(t).fetchSemanticsNodes().isNotEmpty()
    private fun seesText(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun type(t: String, text: String, scroll: Boolean = true) {
        if (scroll) runCatching { tag(t).performScrollTo() }
        tag(t).performTextClearance(); tag(t).performTextInput(text); hideKeyboard()
    }
    private fun waitTag(t: String, ms: Long = 20_000) = rule.waitUntil(ms) { has(t) }
    private fun waitText(t: String, ms: Long = 20_000) = rule.waitUntil(ms) { seesText(t) }
    private fun listTo(list: String, t: String) { tag(list).performScrollToNode(hasTestTag(t)) }
    private val vm get() = rule.activity.vm

    private fun http(path: String, post: Boolean = false): String {
        val c = URL(HOST + path).openConnection() as HttpURLConnection
        if (post) { c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write("{}".toByteArray()) } }
        return c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
    }

    private fun sheetLog(): List<JSONObject> = JSONObject(http("/debug/sheet")).getJSONArray("log").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    private fun geminiCalls(): List<JSONObject> = JSONArray(http("/debug/gemini")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    private fun active(rows: List<JSONObject>) = rows.filter { it.getString("status") == "active" }
    private fun kcal(rows: List<JSONObject>) = rows.sumOf { it.optDouble("kcal", 0.0) }

    private fun waitSent(ms: Long = 30_000) {
        settle()
        rule.waitUntil(ms) { vm.data.value.let { it.pendingMeals.isEmpty() && it.pendingStatus.isEmpty() && it.pendingDays.isEmpty() } && !vm.syncing }
    }

    /** A plate-like JPEG in the app's photo folder, as the camera would leave it. */
    private fun fakePhoto(label: Boolean = false): File {
        val bmp = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(235, 228, 214))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (label) {
            p.color = Color.BLACK; p.textSize = 70f
            listOf("Nutrition Information", "Per 100 g", "Energy 378 kcal", "Protein 75.8 g", "Carbohydrate 6 g", "Fat 6 g").forEachIndexed { i, t -> c.drawText(t, 80f, 160f + i * 140f, p) }
        } else {
            p.color = Color.rgb(200, 200, 205); c.drawCircle(800f, 600f, 520f, p)
            p.color = Color.rgb(214, 170, 110); c.drawCircle(600f, 520f, 180f, p)
            p.color = Color.rgb(220, 170, 40); c.drawCircle(1000f, 480f, 140f, p)
            p.color = Color.rgb(90, 130, 60); c.drawCircle(950f, 820f, 150f, p)
        }
        val f = Photos.newFile(inst.targetContext)
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return f
    }

    private val today get() = Days.dayOf(System.currentTimeMillis(), 4)

    // ------------------------------------------------------------------ tests

    @Test
    fun a_setupAndConnectionCheck() {
        http("/debug/reset", post = true)
        shot("01-diary-first-run")
        assertTrue("first run shows how to start", has("setup-card"))

        tag("tab-settings").performClick(); settle()
        shot("02-settings-empty")
        type("gemini-key", "test-gemini-key")
        press("save-key")
        // the key is checked for real against (fake) Gemini; the Sheet is not set up yet
        waitText("Works (gemini-3.8-flash)")
        waitText("Not connected")
        type("endpoint", "$HOST/exec")
        type("token", "test-token-0123456789abcdef")
        press("check-all")
        waitText("Connected to 'Micro Foods' (script version 3)")
        tag("checks").performScrollTo()
        shot("03-settings-checked")

        type("katori", "160")
        type("piece-chapati", "40")
        press("save-settings")
        waitText("Saved.")
        dismissMessage()
        tag("test-mode").performScrollTo(); tag("test-mode").performClick()
        tag("test-mode").assertIsOn()

        // the key is stored encrypted, never as plain text
        val saved = File(inst.targetContext.filesDir, "microfoods.json").readText()
        assertFalse("key not in plain text", saved.contains("test-gemini-key"))
        assertTrue(vm.data.value.settings.hasGeminiKey)

        tag("tab-diary").performClick(); settle()
        assertFalse("setup card gone once the key is in", has("setup-card"))
    }

    @Test
    fun b_photoMealReadByGeminiAndSentToSheet() {
        tag("daytype-Gym").performClick()
        tag("log-meal").performClick(); settle()
        val photo = fakePhoto()
        rule.runOnUiThread { vm.setPhoto(photo) }
        type("hint", "ghee roti, 3 chapati, bhendi, varan, kharvas", scroll = false)
        tag("slot-Lunch").performClick()
        shot("04-capture-with-photo")
        tag("analyse").performScrollTo(); tag("analyse").performClick()

        // gemini-3.8-flash says "quota exceeded"; the app moves on to gemini-3.5-flash by itself
        waitTag("item-0", 40_000)
        waitText("Read by gemini-3.5-flash")
        shot("05-draft-from-gemini")
        // chapati 3 x 40 g = 120 g -> 242.77 kcal; bhindi 160 ml x 0.7 = 112 g -> 124.10; dal 160 g -> 99.08;
        // ghee 3 tsp = 13.65 g -> 119.85; kharvas (not in the list) AI estimate 90 g x 2.5 -> 225.00; total 810.8
        tag("meal-total").assert(hasText("811 kcal", substring = true))
        listTo("draft-list", "item-4")
        assertTrue("estimate is marked", seesText("AI estimate"))

        // stepper: 3 -> 3.5 -> 3 chapati
        listTo("draft-list", "item-0")
        tag("plus-0").performClick(); settle(200)
        tag("qty-0").assert(hasText("3.5"))
        tag("minus-0").performClick(); settle(200)
        tag("qty-0").assert(hasText("3"))

        // swap varan (dal) for moong dal through the picker
        listTo("draft-list", "item-name-2"); tag("item-name-2").performClick(); settle()
        waitTag("food-search")
        tag("food-search").performTextInput("moong")
        waitTag("food-moong_dal")
        shot("06-food-picker")
        tag("food-moong_dal").performClick(); settle()

        // add a katori of chaas by its Marathi name
        listTo("draft-list", "add-item"); tag("add-item").performClick()
        waitTag("food-search")
        tag("food-search").performTextInput("taak")
        waitTag("food-chaas")
        tag("food-chaas").performClick(); settle()

        // weighed grams for the accuracy test
        listOf("112", "120", "150", "12", "95", "170").forEachIndexed { i, g -> listTo("draft-list", "weighed-$i"); type("weighed-$i", g, scroll = false) }
        listTo("draft-list", "item-0")
        shot("07-draft-edited")
        // moong dal 160 g -> 80.00 and chaas 160 g -> 30.15 instead of dal: 242.77 + 124.10 + 80.00 + 119.85 + 225 + 30.15 = 821.9
        tag("meal-total").assert(hasText("822 kcal", substring = true))
        dismissMessage()
        tag("confirm").performClick()
        waitText("822 kcal")
        shot("08-diary-with-meal")

        waitSent()
        val rows = sheetLog()
        assertEquals(6, rows.size)
        assertEquals(6, active(rows).size)
        assertEquals(821.9, kcal(rows), 0.5)
        assertTrue("estimate row is labelled", rows.any { it.getString("food_id") == "AI_ESTIMATE" && it.getString("item") == "Kharvas" })
        assertEquals("gemini-3.5-flash", rows.first().getString("model"))
        val meals = geminiCalls().filter { it.getString("kind") == "meal" }
        assertEquals("refused, read with hint, read without hint (test mode)", 3, meals.size)
        assertEquals("gemini-3.8-flash", meals[0].getString("model"))
        assertTrue("the photo went along", meals[1].getInt("imageBytes") > 10_000 && meals[1].getString("hint").contains("kharvas"))
        assertTrue("photo-only reading has no hint", meals[2].isNull("hint") && meals[2].getBoolean("image"))
        assertTrue("day type reached the Days tab", JSONObject(http("/debug/sheet")).getJSONArray("days").toString().contains("Gym"))
    }

    @Test
    fun c_editQuickAddAndDelete() {
        // edit: 3 -> 2 chapati; the Sheet keeps the old rows marked 'replaced'
        listTo("diary-list", "meal-Lunch"); tag("meal-Lunch").performClick(); settle()
        waitText("Edit meal")
        tag("minus-0").performClick(); tag("minus-0").performClick(); settle(200)
        tag("qty-0").assert(hasText("2"))
        // 821.88 - 40 g of chapati (80.92) = 740.96
        tag("meal-total").assert(hasText("741 kcal", substring = true))
        shot("09-edit-meal")
        tag("confirm").performClick()
        waitText("Meal updated.")
        waitSent()
        var rows = sheetLog()
        assertEquals(12, rows.size)
        assertEquals(6, rows.count { it.getString("status") == "replaced" })
        assertEquals(740.96, kcal(active(rows)), 0.5)

        // quick add: totals only, no AI
        dismissMessage()
        tag("log-meal").performClick(); settle()
        tag("slot-Snacks").performClick()
        tag("quick").performScrollTo(); tag("quick").performClick()
        waitTag("quick-kcal")
        tag("quick-name").performTextInput("Office samosa")
        tag("quick-kcal").performTextInput("260")
        tag("quick-protein").performTextInput("5")
        hideKeyboard()
        shot("10-quick-add")
        tag("quick-add").performClick(); settle()
        tag("meal-total").assert(hasText("260 kcal", substring = true))
        tag("confirm").performClick()
        waitText("Saved: 260 kcal")
        waitSent()
        assertTrue(sheetLog().any { it.getString("food_id") == "QUICK_ADD" && it.getString("status") == "active" })

        // delete it from the meal's menu
        dismissMessage()
        listTo("diary-list", "meal-menu-Snacks"); tag("meal-menu-Snacks").performClick(); settle()
        tag("menu-delete").performClick(); settle()
        shot("11-delete-confirm")
        tag("confirm-ok").performClick()
        waitText("Meal deleted.")
        waitSent()
        rows = sheetLog()
        assertEquals("deleted", rows.first { it.getString("food_id") == "QUICK_ADD" }.getString("status"))
        assertFalse(has("meal-Snacks"))
    }

    @Test
    fun d_favouriteOnAnEarlierDayAndWeight() {
        listTo("diary-list", "meal-menu-Lunch"); tag("meal-menu-Lunch").performClick(); settle()
        tag("menu-favourite").performClick(); settle()
        type("fav-name", "Usual lunch", scroll = false)
        tag("fav-name-ok").performClick()
        waitText("Saved to favourites")
        dismissMessage()

        // yesterday: empty, then one tap on the favourite
        tag("day-prev").performClick(); settle()
        waitText("Nothing logged on this day.")
        tag("log-meal").performClick(); settle()
        waitText("for ")
        tag("fav-Usual lunch").performScrollTo()
        shot("12-capture-favourites")
        tag("fav-Usual lunch").performClick(); settle()
        tag("meal-total").assert(hasText("741 kcal", substring = true))
        tag("confirm").performClick()
        waitText("741 kcal")
        val yesterday = today.minusDays(1).toString()
        assertEquals(yesterday, vm.day.toString())

        // weight for that day
        tag("weight-chip").performClick(); settle()
        type("weight", "84.6", scroll = false)
        tag("weight-ok").performClick()
        waitText("84.6 kg")
        shot("13-yesterday-with-favourite")
        waitSent()
        val rows = active(sheetLog()).filter { it.getString("day") == yesterday }
        assertEquals(6, rows.size)
        assertTrue(JSONObject(http("/debug/sheet")).getJSONArray("days").toString().contains("84.6"))
        tag("day-today").performClick(); settle()
    }

    @Test
    fun e_labelScanAndWeek() {
        tag("tab-foods").performClick(); settle()
        val label = fakePhoto(label = true)
        rule.runOnUiThread { vm.scanLabel(label) }
        waitTag("label-form", 30_000)
        listTo("foods-list", "label-form")
        tag("label-name").assert(hasText("MuscleBlaze Raw Whey"))
        tag("label-scoop").assert(hasText("33"))
        shot("14-label-read")
        tag("label-add").performScrollTo(); tag("label-add").performClick()
        waitText("Added MuscleBlaze Raw Whey")
        assertTrue(geminiCalls().any { it.getString("kind") == "label" && it.getBoolean("image") })

        // log a scoop: 33 g x 378 kcal per 100 g = 124.7 kcal
        tag("tab-diary").performClick(); settle()
        tag("log-meal").performClick(); settle()
        tag("slot-Snacks").performClick()
        tag("manual").performScrollTo(); tag("manual").performClick(); settle()
        tag("add-item").performClick()
        waitTag("food-search")
        tag("food-search").performTextInput("whey")
        waitTag("food-my_muscleblaze_raw_whey")
        tag("food-my_muscleblaze_raw_whey").performClick(); settle()
        tag("meal-total").assert(hasText("125 kcal", substring = true))
        tag("confirm").performClick()
        waitText("Saved: 125 kcal")

        tag("tab-week").performClick(); settle()
        waitTag("week-summary")
        shot("15-week")
        listTo("week-list", "copy-claude"); tag("copy-claude").performSemanticsAction(SemanticsActions.OnClick)
        waitText("Copied")
        val text = vm.claudeText(AppVm.mondayOf(today), today)
        assertTrue(text.contains("2300 kcal and 175 g protein"))
        assertTrue(text.contains("MuscleBlaze Raw Whey"))
        listTo("week-list", "chart-protein")
        shot("16-week-charts")
    }

    @Test
    fun f_offlineQueueCatchesUp() {
        // a Sheet link that cannot be reached: the meal is kept and waits
        tag("tab-settings").performClick(); settle()
        type("endpoint", "http://10.0.2.2:9/exec")
        press("save-settings")
        tag("tab-diary").performClick(); settle()
        tag("log-meal").performClick(); settle()
        tag("slot-Dinner").performClick()
        tag("quick").performScrollTo(); tag("quick").performClick()
        waitTag("quick-kcal")
        tag("quick-kcal").performTextInput("500"); hideKeyboard()
        tag("quick-add").performClick(); settle()
        tag("confirm").performClick()
        // no pop-up for a background send that failed: the diary says what is waiting
        waitTag("sync-now", 60_000)
        shot("17-waiting-offline")
        assertEquals(1, vm.data.value.pendingMeals.size)

        // back online: one tap sends it
        tag("tab-settings").performClick(); settle()
        type("endpoint", "$HOST/exec")
        press("save-settings")
        tag("tab-diary").performClick(); settle()
        // the failed send may still be running (the bad link can take ~40 s to give up): the tap queues a fresh one
        tag("sync-now").performClick()
        waitText("Everything is in the Sheet.", 90_000)
        waitSent()
        assertTrue(active(sheetLog()).any { it.getString("slot") == "Dinner" && it.getDouble("kcal") == 500.0 })
    }

    @Test
    fun g_dataSurvivesRestart() {
        rule.activityRule.scenario.recreate()
        settle()
        waitTag("meal-Lunch")
        val saved = File(inst.targetContext.filesDir, "microfoods.json").readText()
        assertTrue(saved.contains("Usual lunch"))
        assertTrue(saved.contains("my_muscleblaze_raw_whey"))
        assertFalse(saved.contains("test-gemini-key"))
        shot("18-after-restart")
    }

    @Test
    fun h_typedMealWaterSupplementsAndSuggestions() {
        // water and supplements: one tap each
        tag("water-250").performClick(); tag("water-500").performClick()
        waitText("0.75 of 3 L")
        tag("supplements").performClick(); settle()
        type("supps", "Creatine 5 g, Vitamin D", scroll = false)
        tag("supps-ok").performClick(); settle()
        waitTag("take-Creatine 5 g")
        tag("take-Creatine 5 g").performClick(); settle()

        // plain text is read on the phone: no Gemini call. 2 bhakri = 400.8 kcal, 160 ml pithla = 144.2 -> 545
        val calls = geminiCalls().size
        tag("log-meal").performClick(); settle()
        tag("slot-Breakfast").performClick()
        type("hint", "2 bhakri, 1 katori pithla")
        shot("19-capture")
        tag("analyse").performScrollTo(); tag("analyse").performClick()
        waitText("Read on the phone")
        tag("meal-total").assert(hasText("545 kcal", substring = true))
        shot("20-draft-read-on-phone")
        assertEquals("no AI call for plain text", calls, geminiCalls().size)
        dismissMessage()
        tag("confirm").performClick()
        waitText("Saved: 545 kcal")
        dismissMessage()
        shot("21-diary")

        // what to eat now
        listTo("diary-list", "next-card"); tag("next-card").performClick(); settle()
        waitText("Fits the kcal you have left")
        shot("22-what-to-eat")
        val first = com.microfoods.core.Coach.next(vm.data.value, vm.db, vm.today()).first()
        listTo("diary-list", "next-${first.food.id}"); tag("next-${first.food.id}").performClick(); settle()
        waitTag("item-0")
        tag("confirm").performClick(); waitText("Saved:")
        waitSent()
        val day = JSONObject(http("/debug/sheet")).getJSONArray("days").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.first { it.getString("day") == today.toString() }
        assertEquals(750, day.getInt("water_ml")); assertEquals("Creatine 5 g", day.getString("supplements"))
    }

    @Test
    fun i_barcodeAndRecipe() {
        tag("log-meal").performClick(); settle()
        tag("slot-Snacks").performClick()
        rule.runOnUiThread { vm.barcode("8901234567894") }
        waitTag("label-form", 30_000)
        tag("label-name").assert(hasText("Testbrand Masala Oats"))
        tag("label-serving").assert(hasText("40"))
        shot("23-barcode-found")
        listTo("draft-list", "label-form"); tag("label-add").performScrollTo(); tag("label-add").performClick(); settle()
        // 40 g x 390 kcal per 100 g = 156
        waitTag("item-0")
        tag("meal-total").assert(hasText("156 kcal", substring = true))
        dismissMessage()
        // the same pack again: straight onto the meal, no lookup
        rule.runOnUiThread { vm.barcode("8901234567894") }
        settle()
        tag("meal-total").assert(hasText("312 kcal", substring = true))
        // an unknown pack asks for its label once, and remembers the barcode
        rule.runOnUiThread { vm.barcode("8900000000001") }
        waitText("not in Open Food Facts", 30_000)
        val label = fakePhoto(label = true)
        rule.runOnUiThread { vm.scanLabel(label) }
        waitText("Check these numbers", 30_000)
        assertEquals("8900000000001", vm.label?.barcode)
        rule.runOnUiThread { vm.cancelDraft() }
        settle()

        tag("tab-foods").performClick(); settle()
        tag("recipe").performClick(); settle()
        tag("recipe-text").performTextInput("Dudhi kofta: 1 dudhi, 50 g besan, 2 tbsp oil. Makes 4 katori")
        hideKeyboard()
        tag("recipe-ok").performClick()
        waitTag("label-form", 30_000)
        listTo("foods-list", "label-form")
        tag("label-serving").assert(hasText("180"))
        shot("24-recipe")
        tag("label-add").performScrollTo(); tag("label-add").performClick()
        waitText("Added Dudhi kofta")
    }

    @Test
    fun j_scaleScreenshotAndBodyTab() {
        // five weeks of history: 2,100 kcal a day while the weight falls 0.4 kg a week
        val t = vm.today()
        Repo.update { d0 ->
            var d = d0
            for (i in 1L..34L) if (d.mealsOn(t.minusDays(i).toString()).isEmpty()) d = d.addMeal(
                com.microfoods.core.Meal.confirm(
                    listOf(com.microfoods.core.DraftItem(foodId = "chapati", seenAs = "Chapati", qty = 1038.0, unit = "g")), vm.db, d.settings.portions,
                    System.currentTimeMillis() - i * 86_400_000L, "Lunch", "", null, null, "", false, 0, day = t.minusDays(i)),
            )
            for (i in 2L..34L step 4) d = d.editDay(t.minusDays(i).toString()) {
                it.copy(weightKg = 82.4 + 0.4 * i / 7 + (if (i % 8 == 2L) 0.3 else -0.3), body = mapOf("body_fat_pct" to 23.5 + i * 0.03, "muscle_kg" to 59.6), dayType = "Gym")
            }
            d
        }
        // shared from the Dr Trust app
        val pic = fakePhoto(label = true)
        rule.runOnUiThread { vm.shared = pic }
        waitTag("shared-scale"); shot("25-shared-picture")
        tag("shared-scale").performClick()
        waitTag("scale-save", 30_000)
        tag("scale-weight").assert(hasText("82.4"))
        tag("scale-body_fat_pct").assert(hasText("23.6"))
        shot("26-scale-check")
        tag("scale-save").performClick()
        waitText("Saved: 82.4 kg, 23.6% body fat.")
        dismissMessage()
        shot("27-body")
        listTo("body-list", "energy"); shot("28-body-energy")
        assertTrue("maintenance shown: ", seesText("kcal a day"))
        listTo("body-list", "gym"); tag("trained-Legs").performScrollTo(); tag("trained-Legs").performClick(); settle()
        assertEquals("Gym", vm.data.value.dayNote(t.toString())?.dayType)
        shot("29-body-gym")
        waitSent(60_000)
        val day = JSONObject(http("/debug/sheet")).getJSONArray("days").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.first { it.getString("day") == t.toString() }
        assertEquals(23.6, day.getDouble("body_fat_pct"), 0.001); assertEquals("Legs", day.getString("trained"))
        // a weight far off the last one is questioned (the family shares the scale)
        assertTrue(vm.notYou(64.0)!!.contains("Is it yours?")); assertEquals(null, vm.notYou(82.0))

        val me = fakePhoto()
        rule.runOnUiThread { vm.saveProgressPhoto(me) }
        waitText("Progress photo saved")
        assertEquals(1, Photos.progressDir(inst.targetContext).listFiles()!!.size)

        tag("tab-week").performClick(); settle()
        listTo("week-list", "micros"); shot("30-vitamins")
    }

    @Test
    fun k_watchDataThroughHealthConnect() {
        val ctx = inst.targetContext
        assertTrue("Health Connect on this emulator", Health.available(ctx))
        val end = Instant.now().minusSeconds(3600)
        kotlinx.coroutines.runBlocking {
            val hc = HealthConnectClient.getOrCreate(ctx)
            hc.insertRecords(listOf(
                StepsRecord(startTime = end.minusSeconds(1800), startZoneOffset = null, endTime = end, endZoneOffset = null, count = 4321, metadata = Metadata.manualEntry()),
                ExerciseSessionRecord(startTime = end.minusSeconds(2700), startZoneOffset = null, endTime = end, endZoneOffset = null,
                    exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, metadata = Metadata.manualEntry()),
                SleepSessionRecord(startTime = end.minusSeconds(12 * 3600), startZoneOffset = null, endTime = end.minusSeconds(5 * 3600), endZoneOffset = null, metadata = Metadata.manualEntry()),
            ))
            assertTrue("read permissions", Health.granted(ctx).containsAll(Health.PERMISSIONS))
        }
        rule.runOnUiThread { vm.watchGranted(Health.PERMISSIONS) }
        waitText("Watch data read")
        val days = vm.data.value.days
        assertTrue("steps", days.any { it.watch["steps"] == 4321.0 }); assertTrue("sleep", days.any { it.watch["sleep_min"] == 420.0 }); assertTrue("workout", days.any { it.watch["workout_min"] == 45.0 })
        dismissMessage()
        tag("tab-body").performClick(); settle()
        listTo("body-list", "watch"); shot("31-watch")
    }

    @Test
    fun l_widgetReminderDarkAndBackup() {
        val ctx = inst.targetContext
        // the widget, drawn the way a launcher would
        rule.runOnUiThread {
            val host = FrameLayout(ctx)
            val v = DayWidget.views(ctx).apply(ctx, host)
            val w = 900; val h = 420
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
            FileOutputStream(File(File(ctx.getExternalFilesDir(null), "shots").apply { mkdirs() }, "32-widget.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val before = vm.data.value.dayNote(vm.today().toString())!!.waterMl
        ctx.sendBroadcast(Intent(ctx, DayWidget::class.java).setAction(DayWidget.ADD_WATER))
        rule.waitUntil(20_000) { vm.data.value.dayNote(vm.today().toString())!!.waterMl == before + 250 }

        // reminders: silent for a meal that is logged, shown for one that is not
        assertFalse(Nudge.show(ctx, com.microfoods.core.Reminders.Kind.WEIGH))
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val dinner = vm.data.value.mealsOn(vm.today().toString()).filter { it.slot == "Dinner" || it.slot == "Late" }
        dinner.forEach { m -> Repo.update { it.deleteMeal(m) } }
        assertTrue(Nudge.show(ctx, com.microfoods.core.Reminders.Kind.DINNER))
        rule.waitUntil(10_000) { nm.activeNotifications.any { it.id == 201 } }
        nm.cancelAll()

        // opened from the widget: straight to logging
        rule.runOnUiThread { vm.go(Go.LOG) }
        waitTag("analyse"); rule.runOnUiThread { vm.cancelDraft() }

        // backup and restore, then dark mode
        val meals = vm.data.value.meals.size
        val text = vm.backupFile().readText()
        assertFalse(text.contains("test-token"))
        rule.runOnUiThread { vm.deleteMeal(vm.data.value.meals.first()); vm.restore(text) }
        settle()
        assertEquals(meals, vm.data.value.meals.size); assertTrue(vm.data.value.settings.hasGeminiKey)
        rule.runOnUiThread { vm.skipSettingsSave = false }
        dismissMessage()
        tag("tab-settings").performClick(); settle()
        tag("remind").performScrollTo(); tag("remind").performClick(); settle()
        assertTrue(vm.data.value.settings.remind)
        tag("look-dark").performScrollTo(); shot("33-settings")
        tag("look-dark").performClick(); settle()
        tag("tab-diary").performClick(); settle(); shot("34-dark-diary")
        tag("tab-body").performClick(); settle(); shot("35-dark-body")
        tag("tab-week").performClick(); settle(); shot("36-dark-week")
        tag("tab-diary").performClick(); settle(); tag("log-meal").performClick(); settle(); shot("37-dark-capture")
        rule.runOnUiThread { vm.cancelDraft(); vm.saveSettings(vm.data.value.settings.copy(look = "auto")) }
    }

    companion object {
        const val HOST = "http://10.0.2.2:8080"
    }
}
