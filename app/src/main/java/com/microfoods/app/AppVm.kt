package com.microfoods.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.microfoods.core.AppData
import com.microfoods.core.Barcode
import com.microfoods.core.Body
import com.microfoods.core.DayNote
import com.microfoods.core.Days
import com.microfoods.core.DraftItem
import com.microfoods.core.Export
import com.microfoods.core.Favourite
import com.microfoods.core.Food
import com.microfoods.core.Gemini
import com.microfoods.core.Meal
import com.microfoods.core.Metrics
import com.microfoods.core.Nutrients
import com.microfoods.core.Portion
import com.microfoods.core.Settings
import com.microfoods.core.TextParse
import com.microfoods.core.Units
import com.microfoods.core.int
import com.microfoods.core.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

enum class Tab { DIARY, BODY, WEEK, FOODS, SETTINGS }
enum class Flow { NONE, CAPTURE, DRAFT }

/** The meal being logged or edited, from the first photo to Confirm. */
data class Draft(
    val mealId: String = UUID.randomUUID().toString(),
    val at: Long = System.currentTimeMillis(),
    val slot: String = Days.suggestSlot(System.currentTimeMillis()),
    /** The day this meal counts for; null = by the clock (before 4 AM counts for the day before). */
    val forDay: LocalDate? = null,
    val photoFile: String? = null,
    val hint: String = "",
    val items: List<DraftItem> = emptyList(),
    val model: String = "",
    val note: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    /** The error is about the Gemini key: offer Settings rather than Try again. */
    val needsKey: Boolean = false,
    val aiItemsDeleted: Int = 0,
    val analysed: Boolean = false,
    /** The saved meal this draft edits; null = a new meal. */
    val editing: Meal? = null,
    /** Open the quick-add box as soon as the draft shows. */
    val quickOpen: Boolean = false,
    /** Lines read on the phone from typed text: replaced, not doubled, when the text is read again. */
    val parsed: Set<String> = emptySet(),
)

/** One line of the connection check: ok = null while it runs. */
data class CheckLine(val ok: Boolean?, val title: String, val detail: String)

/** A food being added: from a label photo, a barcode, a described recipe, or typed in. */
data class LabelForm(
    val name: String = "", val per100: Nutrients? = null, val servingG: Double? = null, val fromScan: Boolean = false,
    val source: String = "My label", val barcode: String? = null, val note: String = "",
)

/** A weigh-in being checked before it is saved. */
data class ScaleForm(val day: LocalDate, val weightKg: Double? = null, val body: Map<String, Double> = emptyMap(), val fromPhoto: Boolean = false, val warning: String? = null)

class AppVm(app: Application) : AndroidViewModel(app) {
    init { Repo.init(app) }

    val data: StateFlow<AppData> = Repo.state
    val db get() = Repo.db

    var tab by mutableStateOf(Tab.DIARY)
    var flow by mutableStateOf(Flow.NONE)
        private set
    /** The day the diary shows. */
    var day by mutableStateOf(today())
    /** Monday of the week the Week tab shows. */
    var weekStart by mutableStateOf(mondayOf(today()))
    var draft by mutableStateOf<Draft?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var syncing by mutableStateOf(false)
        private set
    var checks by mutableStateOf<List<CheckLine>>(emptyList())
        private set
    /** Version of the Sheet script, from the last check (1 = the first version, without edit support). */
    var scriptVersion by mutableStateOf<Int?>(null)
        private set
    var label by mutableStateOf<LabelForm?>(null)
    var labelBusy by mutableStateOf(false)
        private set

    /** The weigh-in card, when open. */
    var scale by mutableStateOf<ScaleForm?>(null)
    /** What is being read right now ("Reading the scale..."), or null. */
    var busy by mutableStateOf<String?>(null)
        private set
    /** A picture shared from another app, waiting for "what is it?". */
    var shared by mutableStateOf<File?>(null)
    /** Set when the widget, a reminder or the icon's menu asked for the scanner or the microphone. */
    var askFor by mutableStateOf<String?>(null)

    private val settings: Settings get() = data.value.settings
    private val ctx get() = getApplication<Application>()

    fun today(): LocalDate = Days.dayOf(System.currentTimeMillis(), data.value.settings.portions.dayEndHour)

    // ---------------------------------------------------------------- diary navigation

    fun goDay(delta: Long) {
        val next = day.plusDays(delta)
        if (!next.isAfter(today())) day = next
    }

    fun showDay(d: LocalDate) { day = if (d.isAfter(today())) today() else d }

    fun goWeek(delta: Long) {
        val next = weekStart.plusWeeks(delta)
        if (!next.isAfter(today())) weekStart = next
    }

    // ---------------------------------------------------------------- starting a meal

    private fun dayForNew(): LocalDate? = if (day == today()) null else day

    fun startMeal() {
        draft = Draft(forDay = dayForNew())
        flow = Flow.CAPTURE
    }

    /** Opened from the widget, a reminder or a long press on the icon. */
    fun go(what: String) {
        if (what == Go.BODY) { cancelDraft(); tab = Tab.BODY; return }
        if (flow == Flow.NONE || draft?.analysed != true) { tab = Tab.DIARY; day = today(); startMeal() }
        if (what == Go.SCAN || what == Go.SPEAK) askFor = what
    }

    fun setPhoto(file: File?) { draft = draft?.copy(photoFile = file?.absolutePath) }
    fun setHint(h: String) { draft = draft?.copy(hint = h.take(300)) }
    fun setSlot(s: String) { draft = draft?.copy(slot = s) }

    /** Skip the AI: an empty draft card where you add foods yourself. */
    fun manualEntry() {
        draft = (draft ?: Draft(forDay = dayForNew())).copy(analysed = true, error = null, loading = false)
        flow = Flow.DRAFT
    }

    /** Totals you know (a restaurant thali, a packed snack): no AI, no food list. */
    fun startQuickAdd() {
        draft = (draft ?: Draft(forDay = dayForNew())).copy(analysed = true, quickOpen = true)
        flow = Flow.DRAFT
    }

    fun quickShown() { draft = draft?.copy(quickOpen = false) }

    fun logFavourite(f: Favourite) {
        val base = draft ?: Draft(forDay = dayForNew())
        draft = base.copy(items = f.items.map { it.copy(key = UUID.randomUUID().toString()) }, slot = f.slot.ifBlank { base.slot }, analysed = true, hint = "")
        flow = Flow.DRAFT
    }

    /** A saved meal on the draft card again, for the day the diary shows. */
    fun logAgain(m: Meal) {
        draft = Draft(forDay = dayForNew(), slot = m.slot, items = m.items.filter { it.status == "active" }.map { it.toDraft(keepAi = false) }, analysed = true)
        flow = Flow.DRAFT
    }

    fun editMeal(m: Meal) {
        draft = Draft(
            mealId = m.mealId, at = m.loggedAt, slot = m.slot, forDay = LocalDate.parse(m.day), photoFile = m.photoFile, hint = m.hint,
            items = m.items.filter { it.status == "active" }.map { it.toDraft(keepAi = true) }, model = m.model,
            aiItemsDeleted = m.aiItemsDeleted, analysed = true, editing = m,
        )
        flow = Flow.DRAFT
    }

    // ---------------------------------------------------------------- Gemini

    fun geminiKey(): String? = settings.geminiKeyEnc.takeIf { it.isNotEmpty() }?.let(KeyVault::decrypt)

    /** What the microphone heard: added to the text, and read at once unless a photo is waiting for a hint. */
    fun spoken(text: String) {
        val d = draft ?: return
        setHint(listOf(d.hint.trim().trimEnd(','), text.trim()).filter { it.isNotEmpty() }.joinToString(", "))
        if (d.photoFile == null) analyse()
    }

    /** A line straight onto the meal: a suggestion you tapped. */
    fun startWith(p: Portion) {
        draft = Draft(forDay = dayForNew(), items = listOf(p.toDraft()), analysed = true)
        flow = Flow.DRAFT
    }

    /** All meals of another day, logged again for the day the diary shows. */
    fun copyDay(from: LocalDate) {
        val to = day
        val meals = data.value.mealsOn(from.toString())
        if (meals.isEmpty()) { message = "Nothing was logged on that day."; return }
        val now = System.currentTimeMillis()
        Repo.update { d ->
            meals.foldIndexed(d) { i, a, m ->
                val items = m.items.filter { it.status == "active" }.map { it.toDraft(keepAi = false) }
                a.addMeal(Meal.confirm(items, db, settings.portions, now + i, m.slot, "", null, null, "", false, 0, day = to))
            }
        }
        message = "Copied ${meals.size} meal(s). Tap one to change it."
        afterChange()
    }

    private fun keyMissingText(): String =
        if (settings.hasGeminiKey) "Your Gemini key could not be read on this phone. Paste it again in Settings."
        else "To read photos, add your free Gemini key in Settings. You can still add foods yourself below."

    fun analyse() {
        val d = draft ?: return
        if (d.photoFile == null && d.hint.isBlank()) { message = "Take a photo or type what you ate."; return }
        flow = Flow.DRAFT
        // plain text like "3 chapati, 1 katori varan" needs no AI: read on the phone, instantly and offline
        if (d.photoFile == null) TextParse.parse(d.hint, db)?.let { lines ->
            draft = d.copy(
                items = d.items.filter { it.aiQty == null && it.key !in d.parsed } + lines, parsed = lines.map { it.key }.toSet(),
                analysed = true, loading = false, error = null, needsKey = false, model = "", note = "Read on the phone.",
            )
            return
        }
        val key = geminiKey()
        if (key == null) {
            draft = d.copy(analysed = true, needsKey = true, error = if (d.photoFile == null) "Some of that needs the AI to read. Add your free Gemini key in Settings, or pick the foods below." else keyMissingText())
            return
        }
        draft = d.copy(loading = true, error = null, needsKey = false)
        val s = settings
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    d.photoFile?.let(Photos::shrink)
                    val b64 = Photos.base64(d.photoFile)
                    val main = GeminiClient.generate(key, s.model, Gemini.mealPrompt(db, d.hint, b64 != null), b64, Gemini.mealSchema()) { Demo.meal(d.hint, true) }
                    var res = Gemini.parseMeal(main.text, db)
                    if (s.testMode && b64 != null && d.hint.isNotBlank()) {
                        // accuracy test: the same photo without the hint, to see what the hint is worth
                        runCatching {
                            val bare = GeminiClient.generate(key, main.model, Gemini.mealPrompt(db, "", true), b64, Gemini.mealSchema()) { Demo.meal(d.hint, false) }
                            res = Gemini.withNoHint(res, Gemini.parseMeal(bare.text, db))
                        }
                    }
                    res to main.model
                }
            }
            val cur = draft ?: return@launch
            if (cur.mealId != d.mealId) return@launch
            draft = result.fold(
                onSuccess = { (a, model) ->
                    cur.copy(
                        // keep lines you added yourself; replace the AI's lines if this is a second reading
                        loading = false, analysed = true, items = cur.items.filter { it.aiQty == null && it.key !in cur.parsed } + a.items, parsed = emptySet(), model = model, note = a.note,
                        error = if (a.items.isEmpty()) "Gemini found no food here. Add foods yourself, or try another photo." else null,
                    )
                },
                onFailure = { e ->
                    cur.copy(loading = false, analysed = true, error = e.message ?: "Could not read the meal.", needsKey = (e as? GeminiClient.Failure)?.error?.keyProblem == true)
                },
            )
        }
    }

    // ---------------------------------------------------------------- draft card edits

    fun updateItem(key: String, change: (DraftItem) -> DraftItem) {
        draft = draft?.let { d -> d.copy(items = d.items.map { if (it.key == key) change(it) else it }) }
    }

    fun removeItem(key: String) {
        draft = draft?.let { d ->
            val gone = d.items.firstOrNull { it.key == key }
            d.copy(items = d.items.filter { it.key != key }, aiItemsDeleted = d.aiItemsDeleted + if (gone?.aiFoodId != null || gone?.aiGrams != null) 1 else 0)
        }
    }

    /** Puts [food] on the line [key], or adds a new line when key is null. Keeps the model's first answer. */
    fun pickFood(key: String?, food: Food) {
        val choices = food.unitChoices()
        val unit = choices.first()
        if (key == null) {
            draft = draft?.let { d -> d.copy(items = d.items + DraftItem(foodId = food.id, seenAs = food.name, qty = if (unit == "g") 100.0 else 1.0, unit = unit, confidence = 1.0)) }
        } else updateItem(key) { item ->
            val grams = item.grams(db, settings.portions)
            val keepUnit = Units.normalize(item.unit) in choices
            item.copy(
                foodId = food.id, estimate = null, fixed = null, manualGrams = null,
                unit = if (keepUnit) Units.normalize(item.unit) else unit,
                qty = when {
                    keepUnit -> item.qty
                    unit == "g" -> Math.round(grams ?: 100.0).toDouble()
                    else -> 1.0
                },
            )
        }
    }

    fun addQuick(name: String, n: Nutrients) {
        draft = draft?.let { d -> d.copy(items = d.items + DraftItem.quick(name, n)) }
    }

    fun gramsOf(item: DraftItem): Double? = item.grams(db, settings.portions)

    fun confirm() {
        val d = draft ?: return
        if (d.items.isEmpty()) { message = "Add at least one food."; return }
        val s = settings
        val old = d.editing
        val meal = Meal.confirm(
            d.items, db, s.portions, d.at, d.slot, d.hint, d.photoFile, old?.photoUrl, d.model,
            old?.testMode ?: s.testMode, d.aiItemsDeleted, mealId = d.mealId, day = d.forDay,
        )
        if (meal.items.isEmpty()) { message = "Nothing to save: every line is at 0."; return }
        Repo.update { if (old != null) it.replaceMeal(old, meal) else it.addMeal(meal) }
        draft = null
        flow = Flow.NONE
        tab = Tab.DIARY
        day = LocalDate.parse(meal.day)
        message = when {
            meal.unmatched > 0 -> "Saved. ${meal.unmatched} item(s) have no values and count as 0: tap the meal to fix."
            old != null -> "Meal updated."
            else -> "Saved: ${fmtInt(meal.total.kcal)} kcal, ${fmtInt(meal.total.protein)} g protein."
        }
        afterChange()
    }

    fun cancelDraft() {
        val d = draft
        if (d != null && d.editing == null && !d.analysed) d.photoFile?.let { File(it).delete() }
        draft = null
        label = null
        flow = Flow.NONE
    }

    /** From the draft card back to the photo screen (new meals only). */
    fun backToCapture() {
        if (draft?.editing != null || draft?.loading == true) { cancelDraft(); return }
        flow = Flow.CAPTURE
    }

    // ---------------------------------------------------------------- saved meals

    fun deleteMeal(m: Meal) {
        Repo.update { it.deleteMeal(m) }
        if (draft?.editing?.mealId == m.mealId) { draft = null; flow = Flow.NONE }
        message = "Meal deleted."
        afterChange()
    }

    fun saveFavourite(m: Meal, name: String) {
        Repo.update { it.addFavourite(Favourite.of(m, name.trim())) }
        message = "Saved to favourites: tap it on the New meal screen to log it again."
    }

    fun deleteFavourite(id: String) { Repo.update { it.removeFavourite(id) } }

    // ---------------------------------------------------------------- days

    fun setDayType(day: LocalDate, type: String?) {
        Repo.update { it.setDay(day.toString(), dayType = type) }
        afterChange()
    }

    fun setWeight(day: LocalDate, kg: Double?) {
        Repo.update { it.setDay(day.toString(), weightKg = kg) }
        message = if (kg == null) "Weight removed." else "Weight saved: ${fmt1(kg)} kg."
        afterChange()
    }

    fun addWater(ml: Int) {
        Repo.addWater(ml, day)
        afterChange()
    }

    private fun editDay(d: LocalDate, change: (DayNote) -> DayNote) {
        Repo.update { it.editDay(d.toString(), change) }
        afterChange()
    }

    fun toggleTaken(name: String) = editDay(day) { it.copy(taken = if (name in it.taken) it.taken - name else it.taken + name) }

    fun saveSupplements(text: String) {
        val list = text.split(',', ';', '\n').map { it.trim().take(30) }.filter { it.isNotEmpty() }.distinct().take(12)
        saveSettings(settings.copy(supplements = list))
    }

    /** Ticking a muscle group also makes it a gym day. */
    fun toggleTrained(d: LocalDate, muscle: String) = editDay(d) {
        val t = if (muscle in it.trained) it.trained - muscle else it.trained + muscle
        it.copy(trained = t, dayType = if (t.isNotEmpty() && it.dayType == null) "Gym" else it.dayType)
    }

    // ---------------------------------------------------------------- body

    fun openWeighIn() {
        val n = data.value.dayNote(today().toString())
        scale = ScaleForm(today(), n?.weightKg, n?.body ?: emptyMap())
    }

    /** Reads a scale result from a screenshot or photo; you check the numbers before anything is saved. */
    fun scanScale(file: File) {
        val key = geminiKey()
        if (key == null) { message = "Reading a scale picture needs your free Gemini key (Settings). You can also type the numbers."; file.delete(); openWeighIn(); return }
        busy = "Reading the scale..."
        val s = settings
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    Photos.shrink(file.absolutePath, 2000)   // a long phone screenshot has small print
                    val a = GeminiClient.generate(key, s.model, Gemini.scalePrompt(), Photos.base64(file.absolutePath), Gemini.scaleSchema()) { Demo.SCALE }
                    Gemini.parseScale(a.text, today())
                }
            }
            busy = null
            file.delete()
            r.fold(
                { x -> if (x == null) message = "No weight found in that picture. Try the result screen, or type the numbers." else scale = ScaleForm(x.date ?: today(), x.weightKg, x.body, fromPhoto = true, warning = notYou(x.weightKg)) },
                { e -> message = e.message ?: "Could not read the picture." },
            )
        }
    }

    /** One scale, a whole family: a weight far from your last one is probably somebody else's. */
    fun notYou(kg: Double): String? {
        val last = Body.weights(data.value).lastOrNull()?.takeIf { it.first.isAfter(today().minusDays(60)) }?.second ?: return null
        val diff = kotlin.math.abs(kg - last)
        return if (diff >= 4) "This is ${fmt1(diff)} kg away from your last reading (${fmt1(last)} kg). Is it yours?" else null
    }

    fun saveScale(d: LocalDate, kg: Double, body: Map<String, Double>) {
        val clean = Metrics.clean(body, Metrics.BODY)
        editDay(d) { it.copy(weightKg = kg, body = clean) }
        scale = null
        message = "Saved: ${fmt1(kg)} kg" + (clean["body_fat_pct"]?.let { ", ${fmt1(it)}% body fat." } ?: ".")
    }

    fun setTarget(kcal: Int) {
        saveSettings(settings.copy(kcalTarget = kcal.toDouble()))
        message = "Daily target is now $kcal kcal."
    }

    /** Stays on this phone: not in the gallery, not in the Sheet, never sent to Gemini. */
    fun saveProgressPhoto(file: File) {
        val d = today()
        val name = "$d-${System.currentTimeMillis()}.jpg"
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    Photos.shrink(file.absolutePath, 1600)
                    file.copyTo(File(Photos.progressDir(ctx), name), overwrite = true)
                    file.delete()
                    data.value.dayNote(d.toString())?.photo?.let { old -> File(Photos.progressDir(ctx), old).delete() }
                }.isSuccess
            }
            if (ok) { Repo.update { it.editDay(d.toString()) { n -> n.copy(photo = name) } }; message = "Progress photo saved on this phone only." }
            else message = "Could not save that photo."
        }
    }

    fun deleteProgressPhoto(d: String) {
        data.value.dayNote(d)?.photo?.let { File(Photos.progressDir(ctx), it).delete() }
        Repo.update { it.editDay(d) { n -> n.copy(photo = null) } }
    }

    // ---------------------------------------------------------------- watch

    private var lastWatchRead = 0L

    fun watchGranted(granted: Set<String>) {
        val any = granted.any { it in Health.PERMISSIONS }
        saveSettings(settings.copy(watchOn = any))
        if (any) readWatch(30, loud = true) else message = "No watch data was allowed. You can change that any time."
    }

    fun readWatch(days: Long = 7, loud: Boolean = false) {
        if (!loud && System.currentTimeMillis() - lastWatchRead < 60_000) return
        lastWatchRead = System.currentTimeMillis()
        viewModelScope.launch {
            val t = today()
            val r = withContext(Dispatchers.IO) { runCatching { Health.read(ctx, t.minusDays(days - 1), LocalDate.now(Days.IST)) } }
            r.onSuccess { m ->
                val before = data.value
                val after = Repo.update { Body.mergeWatch(it, m) }
                if (loud) message = if (m.isEmpty()) "Connected, but Health Connect is empty. In Samsung Health: Settings > Health Connect > allow it to share." else "Watch data read for ${m.size} day(s)."
                if (after != before) afterChange()
            }.onFailure { if (loud) message = "Could not read Health Connect: ${it.message ?: "unknown error"}" }
        }
    }

    // ---------------------------------------------------------------- backup

    fun backupFile(): File {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, "microfoods-backup-${today()}.json").apply { writeText(data.value.backupJson()) }
    }

    /** Set by a restore: the Settings screen then leaves without writing back what it showed before. */
    var skipSettingsSave = false

    fun restore(text: String) {
        val next = runCatching { data.value.restoredFrom(text) }.getOrNull()
        if (next == null) { message = "That file is not a Micro Foods backup."; return }
        skipSettingsSave = true
        Repo.replaceAll(next)
        Nudge.schedule(ctx)
        message = "Restored ${next.meals.size} meals and ${next.days.size} days."
    }

    // ---------------------------------------------------------------- sync and settings

    private fun afterChange() {
        if (!Backend.ready(settings)) return
        SyncWorker.enqueue(ctx)
        syncNow(quiet = true)
    }

    private var again = false
    private var againLoud = false

    /**
     * Sends what is waiting. Tapped while a send is already running (say a slow one, before you fixed the link),
     * it runs again right after, with the settings as they are then, and tells you how that went.
     */
    fun syncNow(quiet: Boolean = false) {
        if (!Backend.ready(settings)) {
            if (!quiet) message = "Connect your Google Sheet in Settings to keep a copy there. Everything is saved on the phone."
            return
        }
        if (syncing) {
            again = true
            if (!quiet) { againLoud = true; message = "Sending..." }
            return
        }
        syncing = true
        viewModelScope.launch {
            var loud = !quiet
            while (true) {
                val r = Sync.run(BuildConfig.VERSION_NAME)
                val o = r.getOrNull()
                if (o?.oldScript == true) scriptVersion = 1
                if (loud) message = r.fold(
                    { if (it.oldScript) "Meals sent. Edits and deletes will reach the Sheet after you update its script (Settings)." else "Everything is in the Sheet." },
                    { "Not sent yet: ${it.message}" },
                )
                if (r.isFailure) SyncWorker.enqueue(ctx)
                if (!again) break
                again = false
                loud = againLoud
                againLoud = false
            }
            syncing = false
        }
    }

    fun saveSettings(s: Settings) {
        if (s == settings) return
        Repo.update { it.copy(settings = s) }
        Nudge.schedule(ctx)
    }

    /** Saves the key encrypted. An empty field removes it. */
    fun saveGeminiKey(raw: String) {
        val k = raw.trim().replace(Regex("\\s"), "")
        val enc = if (k.isEmpty()) "" else KeyVault.encrypt(k)
        Repo.update { it.copy(settings = it.settings.copy(geminiKeyEnc = enc)) }
    }

    /** Checks Gemini and the Sheet for real and says in plain words what works and what does not. */
    fun checkAll() {
        val s = settings
        val g0 = CheckLine(null, "Gemini (reads photos)", "Checking...")
        val s0 = CheckLine(null, "Google Sheet (keeps a copy)", "Waiting...")
        checks = listOf(g0, s0)
        viewModelScope.launch {
            val g = withContext(Dispatchers.IO) { checkGemini(s) }
            checks = listOf(g, s0.copy(detail = "Checking..."))
            val sh = withContext(Dispatchers.IO) { checkSheet(s) }
            checks = listOf(g, sh, queueLine())
            if (sh.ok == true && Backend.ready(s)) syncNow(quiet = true)
        }
    }

    private fun checkGemini(s: Settings): CheckLine {
        val t = "Gemini (reads photos)"
        val key = s.geminiKeyEnc.takeIf { it.isNotEmpty() }?.let(KeyVault::decrypt)
            ?: return CheckLine(false, t, if (s.hasGeminiKey) "Your key could not be read on this phone. Paste it again above." else "No key yet. Get a free one at aistudio.google.com/app/apikey and paste it above.")
        return try {
            val a = GeminiClient.generate(key, s.model, "Reply with the JSON {\"ok\": true}.", null, null) { Demo.PING }
            CheckLine(true, t, if (a.model == s.model || a.model == "demo") "Works (${a.model})." else "Works. ${s.model} was busy or out of free quota, so ${a.model} answered.")
        } catch (e: Exception) {
            CheckLine(false, t, e.message ?: "Could not reach Gemini.")
        }
    }

    private fun checkSheet(s: Settings): CheckLine {
        val t = "Google Sheet (keeps a copy)"
        if (s.endpoint.isBlank()) return CheckLine(false, t, "Not connected. Optional: the app works on its own; the Sheet keeps a copy and emails a Sunday report.")
        if (!Backend.ready(s)) return CheckLine(false, t, "The link must start with https:// and end in /exec, and the token is the long one from the script log.")
        return try {
            val m = Backend(s).callObj(mapOf("action" to "ping"))
            val v = m.int("version") ?: 1
            scriptVersion = v
            Repo.update { it.onScriptVersion(v) }
            if (v < 2) CheckLine(true, t, "Connected to '${m.str("sheet")}'. Its script is the first version: meals reach the Sheet, but edits and deletes need the update below.")
            else CheckLine(true, t, "Connected to '${m.str("sheet")}' (script version $v)." + if (v < 3) " Meals and weight reach it; water, body and watch numbers need the update below." else "")
        } catch (e: Exception) {
            CheckLine(false, t, e.message ?: "Could not connect.")
        }
    }

    private fun queueLine(): CheckLine {
        val d = data.value
        val waiting = d.pendingMeals.size
        val last = d.lastSync
        val lastText = if (last == null) "Nothing sent yet." else "Last send ${stamp.format(Instant.ofEpochMilli(last.at))}: ${last.message}"
        return CheckLine(waiting == 0 && (last == null || last.ok), "Waiting to send", if (waiting == 0) "No meals waiting. $lastText" else "$waiting meal(s) waiting. $lastText")
    }

    // ---------------------------------------------------------------- foods

    fun scanLabel(file: File) {
        val key = geminiKey()
        if (key == null) { message = keyMissingText(); return }
        labelBusy = true
        val s = settings
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    Photos.shrink(file.absolutePath)
                    val a = GeminiClient.generate(key, s.model, Gemini.labelPrompt(), Photos.base64(file.absolutePath), Gemini.labelSchema()) { Demo.LABEL }
                    Gemini.parseLabel(a.text)
                }
            }
            labelBusy = false
            file.delete()
            r.fold(
                { l -> if (l == null) message = "That doesn't look like a nutrition label. Try a sharper photo of the table." else label = LabelForm(l.name, l.per100, l.servingG, fromScan = true, barcode = label?.barcode) },
                { e -> message = e.message ?: "Could not read the label." },
            )
        }
    }

    fun addLabelFood(food: Food) {
        Repo.addFood(food)
        label = null
        if (flow == Flow.DRAFT) pickFood(null, food)
        message = "Added ${food.name} to your foods."
    }

    /** A scanned barcode: your own food if you scanned this pack before, else Open Food Facts, else its label. */
    fun barcode(raw: String) {
        val code = Barcode.clean(raw)
        if (code == null) { message = "That is not a product barcode."; return }
        val logging = flow != Flow.NONE
        db.byBarcode(code)?.let { f ->
            if (logging) { manualEntry(); pickFood(null, f) } else message = "${f.name} is already in your foods."
            return
        }
        labelBusy = true
        if (logging) manualEntry()
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { OpenFoodFacts.lookup(code) } }
            labelBusy = false
            r.fold(
                { l ->
                    label = if (l != null) LabelForm(l.name, l.per100, l.servingG, fromScan = true, source = "Open Food Facts", barcode = code, note = "From Open Food Facts, which people fill in: compare with the pack.")
                    else LabelForm(barcode = code, note = "This pack is not in Open Food Facts. Photograph its nutrition table once; next time the barcode is enough.")
                },
                { e ->
                    label = LabelForm(barcode = code, note = "Could not look it up (${if (e is java.io.IOException && e.message?.startsWith("Open") == true) e.message else "no internet"}). Photograph the nutrition table instead.")
                },
            )
        }
    }

    /** Ingredients in, one food out: values per 100 g of the finished dish, for you to check. */
    fun recipe(text: String) {
        if (text.isBlank()) return
        val key = geminiKey()
        if (key == null) { message = "Working out a recipe needs your free Gemini key (Settings)."; return }
        labelBusy = true
        val s = settings
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { Gemini.parseLabel(GeminiClient.generate(key, s.model, Gemini.recipePrompt(text), null, Gemini.labelSchema()) { Demo.LABEL }.text) }
            }
            labelBusy = false
            r.fold(
                { l -> if (l == null) message = "That doesn't read like a recipe. List the ingredients with amounts." else label = LabelForm(l.name, l.per100, l.servingG, fromScan = true, source = "My recipe (AI estimate)", note = "Worked out by the AI from your ingredients: an estimate.") },
                { e -> message = e.message ?: "Could not work out the recipe." },
            )
        }
    }

    fun removeFood(id: String) {
        Repo.removeFood(id)
        message = "Removed."
    }

    // ---------------------------------------------------------------- export

    fun claudeText(from: LocalDate, to: LocalDate): String = Export.claudePrompt(data.value, from, to) { clock.format(Instant.ofEpochMilli(it)) }

    fun csvFile(from: LocalDate, to: LocalDate): File {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, "microfoods-$from-to-$to.csv").apply { writeText(Export.csv(data.value, from, to) { clock.format(Instant.ofEpochMilli(it)) }) }
    }

    companion object {
        val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(Days.IST)
        val stamp: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(Days.IST)
        fun mondayOf(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())
        fun fmtInt(x: Double) = Math.round(x).toString()
        fun fmt1(x: Double) = "%.1f".format(x)
    }
}
