package com.microfoods.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.WaterDrop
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.microfoods.app.AppVm
import com.microfoods.app.Backend
import com.microfoods.app.Tab
import com.microfoods.core.AppData
import com.microfoods.core.Coach
import com.microfoods.core.Days
import com.microfoods.core.DraftItem
import com.microfoods.core.Meal
import com.microfoods.core.Nutrients
import com.microfoods.core.Settings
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
                containerColor = Leaf, contentColor = OnLeaf,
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
            item { TotalsCard(total, s, if (day == today) Coach.streak(data, today) else 0) }
            item { WaterCard(vm, data) }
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
                    TextButton(onClick = { vm.syncNow() }, modifier = Modifier.testTag("sync-now")) { Text(if (vm.syncing) "Sending..." else "Send now") }
                }
            }
            if (day == today && meals.isNotEmpty()) item { NextCard(vm, data) }
            if (meals.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (day == today) "Nothing logged yet today." else "Nothing logged on this day.", color = Quiet)
                    Hint("Tap Log a meal: photo, voice, barcode, typing, or a usual meal in one tap.")
                    if (data.mealsOn(day.minusDays(1).toString()).isNotEmpty()) TextButton(onClick = { vm.copyDay(day.minusDays(1)) }, modifier = Modifier.testTag("copy-day")) { Text("Same as the day before") }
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
    Card(colors = CardDefaults.cardColors(containerColor = TintAmber), modifier = Modifier.fillMaxWidth().testTag("setup-card")) {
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
fun TotalsCard(n: Nutrients, s: Settings, streak: Int) {
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.testTag("totals")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KcalRing(n.kcal, s.kcalTarget)
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MacroBar("Protein", n.protein, s.proteinTarget)
                    MacroBar("Carbs", n.carbs, s.carbsTarget, limit = true)
                    MacroBar("Fat", n.fat, s.fatTarget, limit = true)
                    MacroBar("Fibre", n.fibre, s.fibreTarget)
                }
            }
            Row {
                Hint("${fmt0(n.kcal)} of ${fmt0(s.kcalTarget)} kcal eaten")
                Spacer(Modifier.weight(1f))
                if (streak >= 2) Hint("$streak days in a row", Leaf)
            }
        }
    }
}

/** Water in taps, and the day's supplements to tick. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaterCard(vm: AppVm, data: AppData) {
    val s = data.settings
    val note = data.dayNote(vm.day.toString())
    val ml = note?.waterMl ?: 0
    var editing by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.WaterDrop, null, tint = Blue, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("${litres(ml)} of ${litres(s.waterTargetMl)} L", Modifier.weight(1f).testTag("water"), fontWeight = FontWeight.Medium)
                TextButton(onClick = { vm.addWater(-250) }, enabled = ml > 0, modifier = Modifier.testTag("water-minus")) { Text("−") }
                TextButton(onClick = { vm.addWater(250) }, modifier = Modifier.testTag("water-250")) { Text("+250") }
                TextButton(onClick = { vm.addWater(500) }, modifier = Modifier.testTag("water-500")) { Text("+500") }
            }
            LinearProgressIndicator(
                progress = { (ml / maxOf(1f, s.waterTargetMl.toFloat())).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(end = 6.dp).height(6.dp),
                color = Blue, trackColor = Track, drawStopIndicator = {},
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                s.supplements.forEach { x ->
                    FilterChip(
                        selected = x in (note?.taken ?: emptyList()), onClick = { vm.toggleTaken(x) }, label = { Text(x) }, modifier = Modifier.testTag("take-$x"),
                        leadingIcon = if (x in (note?.taken ?: emptyList())) ({ Icon(Icons.Filled.Check, "taken", Modifier.size(18.dp)) }) else null,
                    )
                }
                TextButton(onClick = { editing = true }, modifier = Modifier.testTag("supplements")) { Text(if (s.supplements.isEmpty()) "+ Supplements to tick daily" else "Edit") }
            }
        }
    }
    if (editing) TextDialog("Tick off each day", "Creatine 5 g, Vitamin D", s.supplements.joinToString(", "), number = false, tag = "supps", max = 200, onDismiss = { editing = false }) { v ->
        editing = false
        vm.saveSupplements(v)
    }
}

private fun litres(ml: Int): String = "%.2f".format(ml / 1000.0).trimEnd('0').trimEnd('.')

/** What to eat with what is left of the day. */
@Composable
private fun NextCard(vm: AppVm, data: AppData) {
    val today = vm.today()
    val next = remember(data) { Coach.next(data, vm.db, today) }
    if (next.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = TintLeaf), modifier = Modifier.fillMaxWidth().clickable { open = !open }.testTag("next-card")) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("What can I eat now?", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Close" else "Open", tint = Quiet)
            }
            if (open) {
                Hint("Fits the kcal you have left, protein first." + if (Coach.isVegDay(data, today)) " Vegetarian only today." else "")
                next.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable { vm.startWith(p) }.padding(vertical = 9.dp).testTag("next-${p.food.id}"), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.text(), Modifier.weight(1f))
                        Text("${fmt0(p.n.protein)} g P · ${fmt0(p.n.kcal)} kcal", color = Quiet, style = MaterialTheme.typography.bodyMedium)
                    }
                }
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
        colors = CardDefaults.cardColors(containerColor = CardBg),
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
