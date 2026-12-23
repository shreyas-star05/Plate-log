package com.microfoods.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.common.Barcode as MlBarcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.microfoods.core.Barcode
import com.microfoods.core.Days
import com.microfoods.core.Gemini
import com.microfoods.core.Glance
import com.microfoods.core.Reminders
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** What a tap outside the app asks for when it opens: from the widget, a reminder or a long press on the icon. */
object Go {
    const val EXTRA = "go"
    const val LOG = "log"
    const val SCAN = "scan"
    const val SPEAK = "speak"
    const val BODY = "body"

    fun intent(ctx: Context, what: String?): Intent = Intent(ctx, MainActivity::class.java)
        .setAction("com.microfoods.app.GO_${what ?: "open"}").putExtra(EXTRA, what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun pending(ctx: Context, what: String?): PendingIntent =
        PendingIntent.getActivity(ctx, (what ?: "open").hashCode(), intent(ctx, what), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

/** Google's barcode scanner screen (part of Play services): it needs no camera permission. */
object Scanner {
    fun scan(ctx: Context, onCode: (String) -> Unit, onFail: (String) -> Unit) {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(MlBarcode.FORMAT_EAN_13, MlBarcode.FORMAT_EAN_8, MlBarcode.FORMAT_UPC_A, MlBarcode.FORMAT_UPC_E)
            .enableAutoZoom().build()
        runCatching {
            GmsBarcodeScanning.getClient(ctx, options).startScan()
                .addOnSuccessListener { b -> b.rawValue?.let(onCode) }
                .addOnFailureListener { onFail("The scanner could not start. It downloads once from Google Play: check your connection and try again in a minute.") }
        }.onFailure { onFail("The barcode scanner needs Google Play services.") }
    }
}

object OpenFoodFacts {
    /** The emulator test points this at a local stand-in. */
    @Volatile var base: String = Barcode.BASE

    /** Null = the product is not known there. */
    fun lookup(code: String): Gemini.LabelResult? {
        val c = (URL(Barcode.url(base, code)).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 20_000
            setRequestProperty("User-Agent", "MicroFoods/${BuildConfig.VERSION_NAME} (personal Android app)")
        }
        try {
            val status = c.responseCode
            if (status == 404) return null
            if (status !in 200..299) throw IOException("Open Food Facts answered with error $status. Try again in a minute.")
            return Barcode.parse(c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } finally {
            c.disconnect()
        }
    }
}

/** Home screen widget: kcal and protein left, water, and one-tap logging. */
class DayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Repo.init(context)
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ADD_WATER) {
            Repo.init(context)
            Repo.addWater(GLASS_ML)
            if (Backend.ready(Repo.state.value.settings)) SyncWorker.enqueue(context)
        }
    }

    companion object {
        const val ADD_WATER = "com.microfoods.app.ADD_WATER"
        const val GLASS_ML = 250

        fun views(ctx: Context): RemoteViews {
            val d = Repo.state.value
            val n = Glance.now(d, Repo.today())
            val water = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, DayWidget::class.java).setAction(ADD_WATER), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return RemoteViews(ctx.packageName, R.layout.widget).apply {
                setTextViewText(R.id.w_kcal, Glance.kcalLine(n))
                setTextViewText(R.id.w_protein, Glance.proteinLine(n))
                setProgressBar(R.id.w_kcal_bar, 100, n.kcalShare, false)
                setProgressBar(R.id.w_protein_bar, 100, n.proteinShare, false)
                setTextViewText(R.id.w_water, "Water %.2f L  +".format(n.waterMl / 1000.0))
                setOnClickPendingIntent(R.id.w_root, Go.pending(ctx, null))
                setOnClickPendingIntent(R.id.w_log, Go.pending(ctx, Go.LOG))
                setOnClickPendingIntent(R.id.w_speak, Go.pending(ctx, Go.SPEAK))
                setOnClickPendingIntent(R.id.w_water, water)
            }
        }

        fun refresh(ctx: Context) {
            runCatching {
                val m = AppWidgetManager.getInstance(ctx) ?: return
                val ids = m.getAppWidgetIds(ComponentName(ctx, DayWidget::class.java))
                if (ids.isNotEmpty()) m.updateAppWidget(ids, views(ctx))
            }
        }
    }
}

/** Reminders that stay silent when the meal is already logged. Also re-armed after a restart of the phone. */
class Nudge : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Repo.init(context)
        intent.getStringExtra(KIND)?.let { k -> runCatching { show(context, Reminders.Kind.valueOf(k)) } }
        schedule(context)
    }

    companion object {
        private const val KIND = "kind"
        private const val CHANNEL = "reminders"

        private fun pending(ctx: Context, k: Reminders.Kind) = PendingIntent.getBroadcast(
            ctx, 100 + k.ordinal, Intent(ctx, Nudge::class.java).setAction("com.microfoods.app.NUDGE_${k.name}").putExtra(KIND, k.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        /** Sets the next alarm of each kind, or clears them when reminders are off. */
        fun schedule(ctx: Context) {
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            val next = Reminders.next(Repo.state.value.settings, System.currentTimeMillis())
            for (k in Reminders.Kind.entries) {
                val at = next[k]
                if (at == null) am.cancel(pending(ctx, k)) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(ctx, k))
            }
        }

        fun allowed(ctx: Context): Boolean =
            Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        fun show(ctx: Context, k: Reminders.Kind): Boolean {
            val (title, text) = Reminders.text(k, Repo.state.value, Repo.today()) ?: return false
            if (!allowed(ctx)) return false
            ctx.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, "Meal and weigh-in reminders", NotificationManager.IMPORTANCE_DEFAULT))
            val open = if (k == Reminders.Kind.WEIGH) Go.BODY else Go.LOG
            val b = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_plate).setColor(ctx.getColor(R.color.leaf))
                .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(Go.pending(ctx, open)).setAutoCancel(true)
            if (k != Reminders.Kind.WEIGH) b.addAction(0, "Speak it", Go.pending(ctx, Go.SPEAK))
            return try {
                NotificationManagerCompat.from(ctx).notify(200 + k.ordinal, b.build())
                true
            } catch (e: SecurityException) {
                false
            }
        }
    }
}
