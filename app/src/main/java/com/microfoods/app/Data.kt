package com.microfoods.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.core.graphics.scale
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.microfoods.core.AppData
import com.microfoods.core.Days
import com.microfoods.core.Food
import com.microfoods.core.FoodDb
import com.microfoods.core.SyncInfo
import com.microfoods.core.int
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Everything kept on the phone, in one JSON file. Every change goes through [update], which writes the file
 * before the screen sees it, so a confirmed meal is on disk before any network call is tried.
 */
object Repo {
    private val lock = Any()
    private val _state = MutableStateFlow(AppData())
    val state: StateFlow<AppData> get() = _state
    lateinit var db: FoodDb
        private set
    private var file: File? = null
    private var app: Context? = null

    fun init(ctx: Context) = synchronized(lock) {
        if (file != null) return@synchronized
        app = ctx.applicationContext
        val f = File(ctx.filesDir, "microfoods.json")
        val data = runCatching { AppData.parse(if (f.exists()) f.readText() else null) }.getOrElse {
            // never lose a meal to a bad file: keep a copy before starting fresh
            runCatching { f.copyTo(File(ctx.filesDir, "microfoods-unreadable-${System.currentTimeMillis()}.json")) }
            AppData()
        }
        db = FoodDb.parse(ctx.assets.open("foods.json").bufferedReader().use { it.readText() })
        data.customFoods.forEach(db::add)
        file = f
        _state.value = data
    }

    fun update(change: (AppData) -> AppData): AppData = synchronized(lock) {
        val next = change(_state.value)
        val f = file ?: error("Repo not ready")
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(next.toJson())
        if (!tmp.renameTo(f)) { f.writeText(next.toJson()); tmp.delete() }
        _state.value = next
        app?.let(DayWidget::refresh)
        next
    }

    fun today(): LocalDate = Days.dayOf(System.currentTimeMillis(), _state.value.settings.portions.dayEndHour)

    fun addWater(ml: Int, day: LocalDate = today()) =
        update { d -> d.editDay(day.toString()) { it.copy(waterMl = (it.waterMl + ml).coerceIn(0, 15_000)) } }

    /** Replaces everything with a restored backup, the food list included. */
    fun replaceAll(next: AppData) = synchronized(lock) {
        _state.value.customFoods.forEach { db.remove(it.id) }
        next.customFoods.forEach(db::add)
        update { next }
    }

    fun addFood(food: Food) = synchronized(lock) {
        db.add(food)
        update { d -> d.copy(customFoods = d.customFoods.filter { it.id != food.id } + food) }
    }

    fun removeFood(id: String) = synchronized(lock) {
        db.remove(id)
        update { d -> d.copy(customFoods = d.customFoods.filter { it.id != id }) }
    }
}

/** Sample answers: Sheet link "demo" and Gemini key "demo" let you try the app with nothing set up. */
object Demo {
    fun sheet(body: Map<String, Any?>): String = when (body["action"]) {
        "ping" -> """{"ok":true,"app":"micro-foods","version":3,"sheet":"Demo"}"""
        "append" -> """{"ok":true,"added":${(body["rows"] as? List<*>)?.size ?: 0},"skipped":0,"days":0,"version":3}"""
        "set_status" -> """{"ok":true,"updated":${(body["statuses"] as? Map<*, *>)?.size ?: 0},"missing":[]}"""
        else -> """{"ok":false,"error":"Unknown action: ${body["action"]}"}"""
    }

    fun meal(hint: String, withHint: Boolean): String {
        val h = if (withHint) hint.lowercase() else ""
        val items = mutableListOf(
            """{"food_id":"chapati","name":"Chapati","qty":3,"unit":"piece","grams":${if (withHint) 105 else 90},"confidence":0.9,"kcal_100g":300,"protein_100g":9,"carbs_100g":45,"fat_100g":9}""",
            """{"food_id":"bhindi","name":"Bhendi bhaji","qty":1,"unit":"katori","grams":${if (withHint) 130 else 150},"confidence":0.7,"kcal_100g":110,"protein_100g":2,"carbs_100g":8,"fat_100g":8}""",
            """{"food_id":"dal","name":"Varan","qty":1,"unit":"katori","grams":${if (withHint) 160 else 140},"confidence":0.8,"kcal_100g":60,"protein_100g":4,"carbs_100g":8,"fat_100g":1}""",
        )
        if ("ghee" in h) items += """{"food_id":"ghee","name":"Ghee on chapati","qty":3,"unit":"tsp","grams":13,"confidence":0.6,"addon_for":"Chapati","kcal_100g":900,"protein_100g":0,"carbs_100g":0,"fat_100g":100}"""
        if ("kharvas" in h) items += """{"food_id":"NONE","name":"Kharvas","qty":1,"unit":"piece","grams":90,"confidence":0.6,"kcal_100g":250,"protein_100g":8,"carbs_100g":35,"fat_100g":9,"fibre_100g":5}"""
        return """{"items":[${items.joinToString(",")}],"note":"Demo answer"}"""
    }

    const val LABEL = """{"name":"Demo whey","serving_g":33,"kcal_100g":378,"protein_100g":75.8,"carbs_100g":6,"fat_100g":6,"fibre_100g":0}"""
    const val SCALE = """{"weight_kg":83.9,"body_fat_pct":24.3,"muscle_kg":60.2,"body_water_pct":52.1,"visceral_fat":11,"bmr_kcal":1748}"""
    const val PING = """{"ok":true}"""
}

object Photos {
    fun newFile(ctx: Context): File = File(ctx.filesDir, "photos").apply { mkdirs() }.let { File(it, "meal-${System.currentTimeMillis()}.jpg") }

    fun uriFor(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".photos", f)

    fun copyIn(ctx: Context, uri: Uri): File {
        val f = newFile(ctx)
        ctx.contentResolver.openInputStream(uri)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
        return f
    }

    private fun decode(path: String, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val raw = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val bmp = upright(path, raw)
        val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
        return if (scale < 1f) bmp.scale((bmp.width * scale).toInt(), (bmp.height * scale).toInt()) else bmp
    }

    /** Phone cameras save portrait photos lying down with a "turn me" note, which re-saving would lose. */
    private fun upright(path: String, bmp: Bitmap): Bitmap {
        val turn = runCatching { ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrNull()
        val deg = when (turn) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
    }

    /** Where progress photos live: the app's private folder, outside the gallery and outside backups. */
    fun progressDir(ctx: Context): File = File(ctx.filesDir, "progress").apply { mkdirs() }

    /** Shrinks the photo in place to about 1280 px (roughly 150-250 KB), which is plenty to identify food. */
    fun shrink(path: String, maxSide: Int = 1280) {
        val bmp = decode(path, maxSide) ?: return
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
        File(path).writeBytes(out.toByteArray())
    }

    fun base64(path: String?): String? {
        if (path == null) return null
        val f = File(path)
        if (!f.exists()) return null
        return Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
    }

    fun thumb(path: String?, side: Int = 320): Bitmap? = path?.takeIf { File(it).exists() }?.let { decode(it, side) }
}

/**
 * Sends every meal, day note and status change not yet in the Sheet. Safe to run any time: the Sheet skips row
 * ids it already has, and a meal edited while it was being sent is sorted out on the next run.
 */
object Sync {
    private val mutex = Mutex()
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(Days.IST)

    data class Outcome(val meals: Int, val statuses: Int, val oldScript: Boolean, val skipped: Boolean)

    suspend fun run(appVersion: String): Result<Outcome> = mutex.withLock {
        withContext(Dispatchers.IO) {
            val start = Repo.state.value
            if (!Backend.ready(start.settings)) return@withContext Result.success(Outcome(0, 0, false, skipped = true))
            if (start.pendingMeals.isEmpty() && start.pendingDays.isEmpty() && start.pendingStatus.isEmpty()) {
                return@withContext Result.success(Outcome(0, 0, false, skipped = false))
            }
            val r = runCatching {
                val backend = Backend(start.settings)
                var sentMeals = 0
                val meals = start.pendingMeals
                val batches = meals.chunked(6).ifEmpty { listOf(emptyList()) }
                batches.forEachIndexed { i, batch ->
                    val days = if (i == 0) Repo.state.value.pendingDays else emptyList()
                    if (batch.isEmpty() && days.isEmpty()) return@forEachIndexed
                    val rows = batch.flatMap { it.sheetRows(Repo.db.version, appVersion, stamp.format(Instant.ofEpochMilli(it.loggedAt))) }
                    val res = backend.callObj(mapOf("action" to "append", "rows" to rows, "days" to days.map { it.sheetRow() }))
                    val sent = batch.associate { m -> m.mealId to m.items.map { it.rowId }.toSet() }
                    Repo.update { d -> d.onScriptVersion(res.int("version") ?: 1).markSent(sent).markDaysSent(days) }
                    sentMeals += batch.size
                }
                // edits and deletes of meals that were already in the Sheet
                var statuses = 0
                var oldScript = false
                val pending = Repo.state.value.pendingStatus
                if (pending.isNotEmpty()) {
                    try {
                        val res = backend.callObj(mapOf("action" to "set_status", "statuses" to pending))
                        statuses = res.int("updated") ?: 0
                        // rows the Sheet does not have need no change there
                        Repo.update { d -> d.markStatusSynced(pending.keys) }
                    } catch (e: Backend.SheetError) {
                        if (e.message?.contains("Unknown action", ignoreCase = true) == true) oldScript = true else throw e
                    }
                }
                Outcome(sentMeals, statuses, oldScript, skipped = false)
            }
            val msg = r.fold(
                { o -> if (o.oldScript) "Meals sent. Edits and deletes wait for the Sheet script update." else "Everything is in the Sheet." },
                { e -> e.message ?: "Could not reach the Sheet." },
            )
            Repo.update { it.copy(lastSync = SyncInfo(System.currentTimeMillis(), r.isSuccess && r.getOrNull()?.oldScript != true, msg)) }
            r
        }
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Repo.init(applicationContext)
        return if (Sync.run(BuildConfig.VERSION_NAME).isSuccess) Result.success() else Result.retry()
    }

    companion object {
        fun enqueue(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("sync", ExistingWorkPolicy.KEEP, req)
        }
    }
}
