package com.microfoods.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.microfoods.app.ui.CaptureScreen
import com.microfoods.app.ui.DiaryScreen
import com.microfoods.app.ui.DraftScreen
import com.microfoods.app.ui.FoodsScreen
import com.microfoods.app.ui.MessageHost
import com.microfoods.app.ui.PlateTheme
import com.microfoods.app.ui.SettingsScreen
import com.microfoods.app.ui.WeekScreen

class MainActivity : ComponentActivity() {
    val vm: AppVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PlateTheme { App(vm) } }
    }

    override fun onResume() {
        super.onResume()
        val d = vm.data.value
        if (d.pendingMeals.isNotEmpty() || d.pendingDays.isNotEmpty() || d.pendingStatus.isNotEmpty()) vm.syncNow(quiet = true)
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
                Tab.WEEK -> WeekScreen(vm, data)
                Tab.FOODS -> FoodsScreen(vm, data)
                Tab.SETTINGS -> SettingsScreen(vm, data)
            }
        }
    }
}
