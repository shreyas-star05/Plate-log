package com.microfoods.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.microfoods.app.AppVm
import com.microfoods.app.Backend
import com.microfoods.app.Tab
import com.microfoods.core.AppData
import com.microfoods.core.Days
import com.microfoods.core.DraftItem
import com.microfoods.core.Meal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val dayTitle = DateTimeFormatter.ofPattern("EEE d MMM")
private val clock = DateTimeFormatter.ofPattern("H:mm").withZone(Days.IST)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiaryScreen(vm: AppVm, data: AppData) {
    val host = rememberMessages(vm)
    val s = data.settings
    val today = vm.today()
    val day = vm.day
    val key = day.toString()
    val meals = data.mealsOn(key)
    val total = data.totalOn(key)
    val note = data.dayNote(key)
    var picking by remember { mutableStateOf(false) }
    var weightOpen by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Paper,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.goDay(-1) }, modifier = Modifier.testTag("day-prev")) { Icon(Icons.Filled.ChevronLeft, "Previous day") }
                        TextButton(onClick = { picking = true }, modifier = Modifier.testTag("day-title")) {
                            Text(
                                when (day) { today -> "Today, ${day.format(dayTitle)}"; today.minusDays(1) -> "Yesterday, ${day.format(dayTitle)}"; else -> day.format(dayTitle) },
                                fontWeight = FontWeight.SemiBold, color = Ink, style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        IconButton(onClick = { vm.goDay(1) }, enabled = day.isBefore(today), modifier = Modifier.testTag("day-next")) { Icon(Icons.Filled.ChevronRight, "Next day") }
                    }
                },
                actions = { if (day != today) TextButton(onClick = { vm.day = today }, modifier = Modifier.testTag("day-today")) { Text("Today") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = vm::startMeal, modifier = Modifier.testTag("log-meal"),
                icon = { Icon(Icons.Filled.CameraAlt, null) }, text = { Text(if (day == today) "Log a meal" else "Log for ${day.format(DateTimeFormatter.ofPattern("d MMM"))}") },
                containerColor = Leaf, contentColor = Color.White,
            )
        },
        bottomBar = { BottomTabs(vm) },
        snackbarHost = { SnackbarHost(host, Modifier.imePadding()) },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).testTag("diary-list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!s.hasGeminiKey) item { SetupCard(vm) }
            item { TotalsCard(total.kcal, total.protein, total.carbs, total.fat, total.fibre, s.kcalTarget, s.proteinTarget, day == today) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    item {
                        FilterChip(
                            selected = note?.weightKg != null, onClick = { weightOpen = true },
                            leadingIcon = { Icon(Icons.Filled.MonitorWeight, null, Modifier.size(18.dp)) },
                            label = { Text(note?.weightKg?.let { "${fmt1(it)} kg" } ?: "Weight") }, modifier = Modifier.testTag("weight-chip"),
                        )
                    }
                    items(Days.DAY_TYPES) { t ->
                        FilterChip(
                            selected = note?.dayType == t,
                            onClick = { vm.setDayType(day, if (note?.dayType == t) null else t) },
                            label = { Text(t) }, modifier = Modifier.testTag("daytype-$t"),
                        )
                    }
                }
            }
            if (s.testMode) item { Hint("Accuracy test is on: weigh each item and type the grams on the draft card.", Chilli) }
            val waiting = data.pendingMeals.size
            if (Backend.ready(s) && (waiting > 0 || data.pendingDays.isNotEmpty() || data.pendingStatus.isNotEmpty())) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CloudUpload, null, tint = Quiet)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            waiting > 0 -> "$waiting meal(s) waiting to reach the Sheet"
                            data.pendingStatus.isNotEmpty() -> "Edits waiting to reach the Sheet"
                            else -> "Day notes waiting to reach the Sheet"
                        },
                        Modifier.weight(1f), color = Quiet, style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { vm.syncNow() }, enabled = !vm.syncing, modifier = Modifier.testTag("sync-now")) { Text(if (vm.syncing) "Sending..." else "Send now") }
                }
            }
            if (meals.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (day == today) "Nothing logged yet today." else "Nothing logged on this day.", color = Quiet)
                    Hint("Tap Log a meal: take a photo, type what you ate, pick a favourite, or quick-add kcal.")
                }
            }
            items(meals, key = { it.mealId }) { m -> MealCard(vm, m) }
        }
    }

    if (picking) {
        val toMillis = { d: LocalDate -> d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        val todayMs = toMillis(today)
        val state = rememberDatePickerState(
            initialSelectedDateMillis = toMillis(day),
            selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayMs },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { vm.showDay(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    picking = false
                }) { Text("Show") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    if (weightOpen) {
        TextDialog(
            "Weight on ${day.format(dayTitle)}", "kg (Dr Trust scale)", note?.weightKg?.let { fmt1(it) } ?: "", number = true, tag = "weight",
            onDismiss = { weightOpen = false },
        ) { v ->
            weightOpen = false
            val kg = v.toDoubleOrNull()
            if (v.isBlank()) vm.setWeight(day, null)
            else if (kg == null || kg < 30 || kg > 250) vm.message = "Type your weight in kg, like 84.6."
            else vm.setWeight(day, kg)
        }
    }
}

@Composable
private fun SetupCard(vm: AppVm) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4DC)), modifier = Modifier.fillMaxWidth().testTag("setup-card")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Key, null, tint = Amber)
                Spacer(Modifier.width(8.dp))
                Text("One step to read photos", fontWeight = FontWeight.SemiBold)
            }
            Text("Paste your free Gemini key in Settings. Until then you can still log by picking foods or quick-adding kcal.", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { vm.tab = Tab.SETTINGS }, colors = ButtonDefaults.buttonColors(containerColor = Leaf), modifier = Modifier.testTag("setup-open")) { Text("Open Settings") }
        }
    }
}

@Composable
fun TotalsCard(kcal: Double, protein: Double, carbs: Double, fat: Double, fibre: Double, kcalTarget: Double, proteinTarget: Double, showLeft: Boolean) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.testTag("totals")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TargetBar("kcal", kcal, kcalTarget, "")
            TargetBar("protein", protein, proteinTarget, "g")
            Row {
                Text("Carbs ${fmt0(carbs)} g   Fat ${fmt0(fat)} g   Fibre ${fmt0(fibre)} g", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Quiet)
            }
            if (showLeft) {
                val k = kcalTarget - kcal
                val p = proteinTarget - protein
                Text(
                    buildString {
                        append(if (k >= 0) "Left today: ${fmt0(k)} kcal" else "Over by ${fmt0(-k)} kcal")
                        append(if (p > 0) ", ${fmt0(p)} g protein to go" else ", protein target reached")
                    },
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = if (k < 0) Chilli else Leaf,
                )
            }
        }
    }
}

@Composable
private fun MealCard(vm: AppVm, m: Meal) {
    var menu by remember { mutableStateOf(false) }
    var favOpen by remember { mutableStateOf(false) }
    var delOpen by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier.fillMaxWidth().clickable { vm.editMeal(m) }.testTag("meal-${m.slot}"),
    ) {
        Column(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.slot, fontWeight = FontWeight.SemiBold)
                Text("  ${clock.format(Instant.ofEpochMilli(m.loggedAt))}", color = Quiet)
                if (m.testMode) Text("  test", color = Chilli, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text("${fmt0(m.total.kcal)} kcal  ${fmt0(m.total.protein)} g P", fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(6.dp))
                Icon(if (m.synced) Icons.Filled.CloudDone else Icons.Filled.CloudUpload, if (m.synced) "In the Sheet" else "Not in the Sheet yet", tint = if (m.synced) Leaf else Quiet, modifier = Modifier.size(18.dp))
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.testTag("meal-menu-${m.slot}")) { Icon(Icons.Filled.MoreVert, "Meal options") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; vm.editMeal(m) }, modifier = Modifier.testTag("menu-edit"))
                        DropdownMenuItem(text = { Text("Log again") }, onClick = { menu = false; vm.logAgain(m) }, modifier = Modifier.testTag("menu-again"))
                        DropdownMenuItem(text = { Text("Save as favourite") }, onClick = { menu = false; favOpen = true }, modifier = Modifier.testTag("menu-favourite"))
                        DropdownMenuItem(text = { Text("Delete", color = Chilli) }, onClick = { menu = false; delOpen = true }, modifier = Modifier.testTag("menu-delete"))
                    }
                }
            }
            m.items.filter { it.status == "active" }.take(6).forEach { it ->
                Row(Modifier.padding(end = 14.dp)) {
                    Text(
                        if (it.kind == DraftItem.KIND_QUICK) it.name else "${qtyText(it.qty)} ${it.unit} ${it.name}",
                        Modifier.weight(1f), color = Quiet, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    when (it.kind) {
                        DraftItem.KIND_ESTIMATE -> Text("AI est. ", color = Amber, style = MaterialTheme.typography.labelSmall)
                        DraftItem.KIND_NONE -> Text("no values ", color = Chilli, style = MaterialTheme.typography.labelSmall)
                    }
                    Text("${fmt0(it.n.kcal)}", color = Quiet, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (m.items.size > 6) Hint("and ${m.items.size - 6} more")
        }
    }
    if (favOpen) {
        TextDialog("Save as favourite", "Name", "${m.slot}: ${m.items.firstOrNull()?.name ?: ""}".take(40), number = false, tag = "fav-name", onDismiss = { favOpen = false }) { name ->
            favOpen = false
            vm.saveFavourite(m, name)
        }
    }
    if (delOpen) {
        ConfirmDialog("Delete this meal?", "${m.slot}, ${fmt0(m.total.kcal)} kcal. It is also marked deleted in your Sheet.", "Delete", onDismiss = { delOpen = false }) {
            delOpen = false
            vm.deleteMeal(m)
        }
    }
}
