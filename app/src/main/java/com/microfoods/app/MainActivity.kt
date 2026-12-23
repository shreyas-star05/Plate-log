package com.microfoods.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import com.microfoods.app.ui.BodyScreen
import com.microfoods.app.ui.CaptureScreen
import com.microfoods.app.ui.DiaryScreen
import com.microfoods.app.ui.DraftScreen
import com.microfoods.app.ui.FoodsScreen
import com.microfoods.app.ui.MessageHost
import com.microfoods.app.ui.PlateTheme
import com.microfoods.app.ui.ScaleDialog
import com.microfoods.app.ui.SettingsScreen
import com.microfoods.app.ui.SharedDialog
import com.microfoods.app.ui.WeekScreen

class MainActivity : ComponentActivity() {
    val vm: AppVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val data by vm.data.collectAsState()
            PlateTheme(data.settings.look) { App(vm) }
        }
        Nudge.schedule(this)
        // not again when the screen is rebuilt (rotation, dark mode)
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (i.action == Intent.ACTION_SEND) {
            val uri = IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java) ?: return
            runCatching { Photos.copyIn(this, uri) }.onSuccess { vm.shared = it }.onFailure { vm.message = "Could not read that picture." }
        } else i.getStringExtra(Go.EXTRA)?.let(vm::go)
    }

    override fun onResume() {
        super.onResume()
        val d = vm.data.value
        if (d.pendingMeals.isNotEmpty() || d.pendingDays.isNotEmpty() || d.pendingStatus.isNotEmpty()) vm.syncNow(quiet = true)
        if (d.settings.watchOn) vm.readWatch()
        // the diary follows the clock when you come back the next morning
        if (vm.flow == Flow.NONE && vm.day.isBefore(vm.today()) && vm.tab == Tab.DIARY) vm.day = vm.today()
    }
}

@Composable
fun App(vm: AppVm) {
    val data by vm.data.collectAsState()
    BackHandler(enabled = vm.flow != Flow.NONE || vm.tab != Tab.DIARY) {
        when {
            vm.flow == Flow.DRAFT -> vm.backToCapture()
            vm.flow == Flow.CAPTURE -> vm.cancelDraft()
            else -> vm.tab = Tab.DIARY
        }
    }
    MessageHost(vm) {
        when (vm.flow) {
            Flow.CAPTURE -> CaptureScreen(vm, data)
            Flow.DRAFT -> DraftScreen(vm, data)
            Flow.NONE -> when (vm.tab) {
                Tab.DIARY -> DiaryScreen(vm, data)
                Tab.BODY -> BodyScreen(vm, data)
                Tab.WEEK -> WeekScreen(vm, data)
                Tab.FOODS -> FoodsScreen(vm, data)
                Tab.SETTINGS -> SettingsScreen(vm, data)
            }
        }
        vm.shared?.let { SharedDialog(vm, it) }
        vm.scale?.let { ScaleDialog(vm, it) }
    }
}
