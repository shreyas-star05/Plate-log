package com.microfoods.app.ui

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.microfoods.app.AppVm
import com.microfoods.app.Photos
import com.microfoods.app.Tab
import com.microfoods.core.AppData
import com.microfoods.core.Days
import com.microfoods.core.DraftItem
import com.microfoods.core.FoodDb
import com.microfoods.core.Nutrients
import com.microfoods.core.Portions
import com.microfoods.core.Units
import java.time.format.DateTimeFormatter

/** Marker for "add a new line" in the food picker. */
private const val NEW_LINE = "\u0000new"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftScreen(vm: AppVm, data: AppData) {
    val d = vm.draft ?: return
    val host = rememberMessages(vm)
    val db = vm.db
    val p = data.settings.portions
    val test = data.settings.testMode
    var pickerFor by remember { mutableStateOf<String?>(null) }
    var quickOpen by remember { mutableStateOf(false) }
    var delOpen by remember { mutableStateOf(false) }
    val thumb = remember(d.photoFile) { Photos.thumb(d.photoFile, 240)?.asImageBitmap() }
    val total = Nutrients.sum(d.items.mapNotNull { it.nutrients(db, p) })
    val editing = d.editing != null
    LaunchedEffect(d.quickOpen) { if (d.quickOpen) { quickOpen = true; vm.quickShown() } }

    Scaffold(
        containerColor = Paper,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (editing) "Edit meal" else "Check the meal")
                        d.forDay?.let { Hint(it.format(DateTimeFormatter.ofPattern("EEE d MMM"))) }
                    }
                },
                navigationIcon = { IconButton(onClick = vm::backToCapture) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { if (editing) IconButton(onClick = { delOpen = true }, modifier = Modifier.testTag("delete-meal")) { Icon(Icons.Filled.DeleteOutline, "Delete meal", tint = Chilli) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper),
            )
        },
        snackbarHost = { SnackbarHost(host, Modifier.imePadding()) },
        bottomBar = {
            Surface(shadowElevation = 8.dp, color = CardBg) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${fmt0(total.kcal)} kcal  ·  ${fmt1(total.protein)} g protein", fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("meal-total"))
                        val none = d.items.count { it.kind(db) == DraftItem.KIND_NONE }
                        val est = d.items.count { it.kind(db) == DraftItem.KIND_ESTIMATE }
                        when {
                            none > 0 -> Hint("$none item(s) have no values and count as 0: tap to pick a food", Chilli)
                            est > 0 -> Hint("$est item(s) use the AI's own estimate (not in the food list)", Amber)
                        }
                    }
                    Button(
                        onClick = vm::confirm, enabled = !d.loading && d.items.isNotEmpty(),
                        modifier = Modifier.testTag("confirm"), colors = ButtonDefaults.buttonColors(containerColor = Leaf),
                    ) { Text(if (editing) "Save changes" else "Confirm") }
                }
            }
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).testTag("draft-list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (thumb != null) {
                        Image(thumb, "Meal photo", Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        if (d.hint.isNotBlank()) Text("“${d.hint}”", style = MaterialTheme.typography.bodyMedium)
                        if (d.model.isNotBlank() && d.model != "demo") Hint("Read by ${d.model}. Values come from the food list.", Quiet)
                        if (d.model.isBlank() && d.parsed.isNotEmpty()) Hint("Read on the phone, no AI needed.", Quiet)
                        if (d.model == "demo") Hint("Demo answer (Gemini key 'demo').", Quiet)
                    }
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(Days.SLOTS) { s -> FilterChip(selected = d.slot == s, onClick = { vm.setSlot(s) }, label = { Text(s) }) }
                }
            }
            if (d.loading) item {
                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = Leaf)
                    Spacer(Modifier.width(12.dp))
                    Text(if (test && d.photoFile != null && d.hint.isNotBlank()) "Reading the meal (twice, for the accuracy test)..." else "Reading the meal...")
                }
            }
            d.error?.let { e ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = TintRed), modifier = Modifier.testTag("draft-error")) {
                        Column(Modifier.padding(14.dp)) {
                            Text(e, color = Chilli)
                            Row {
                                if (d.needsKey) TextButton(onClick = { vm.cancelDraft(); vm.tab = Tab.SETTINGS }) { Text("Open Settings") }
                                else if (d.photoFile != null || d.hint.isNotBlank()) TextButton(onClick = vm::analyse, modifier = Modifier.testTag("retry")) { Text("Try again") }
                                TextButton(onClick = { pickerFor = NEW_LINE }) { Text("Pick foods") }
                            }
                        }
                    }
                }
            }
            if (vm.labelBusy) item { BusyRow("Looking it up...") }
            vm.label?.let { form -> item(key = "label-form") { LabelFormCard(vm, form) } }
            itemsIndexed(d.items, key = { _, it -> it.key }) { i, item ->
                ItemCard(i, item, db, p, vm, test, onPick = { pickerFor = item.key })
            }
            if (!d.loading) item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { pickerFor = NEW_LINE }, modifier = Modifier.weight(1f).testTag("add-item")) {
                        Icon(Icons.Filled.Add, null); Text(" Add a food")
                    }
                    OutlinedButton(onClick = { quickOpen = true }, modifier = Modifier.weight(1f).testTag("add-quick")) {
                        Icon(Icons.Filled.Bolt, null); Text(" Quick add")
                    }
                }
            }
        }
    }

    pickerFor?.let { target ->
        FoodPicker(db, data.recentFoods, onDismiss = { pickerFor = null }, onQuick = { pickerFor = null; quickOpen = true }) { food ->
            vm.pickFood(if (target == NEW_LINE) null else target, food)
            pickerFor = null
        }
    }
    if (quickOpen) QuickAddDialog(onDismiss = { quickOpen = false }) { name, n -> vm.addQuick(name, n); quickOpen = false }
    if (delOpen) d.editing?.let { m ->
        ConfirmDialog("Delete this meal?", "${m.slot}, ${fmt0(m.total.kcal)} kcal. It is also marked deleted in your Sheet.", "Delete", onDismiss = { delOpen = false }) {
            delOpen = false
            vm.deleteMeal(m)
        }
    }
}

@Composable
private fun ItemCard(i: Int, item: DraftItem, db: FoodDb, p: Portions, vm: AppVm, test: Boolean, onPick: () -> Unit) {
    val food = db.byId(item.foodId)
    val kind = item.kind(db)
    val grams = item.grams(db, p)
    val n = item.nutrients(db, p)
    var editQuick by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth().testTag("item-$i")) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { if (kind == DraftItem.KIND_QUICK) editQuick = true else onPick() }.testTag("item-name-$i")) {
                    when (kind) {
                        DraftItem.KIND_FOOD -> {
                            Text(food!!.name, fontWeight = FontWeight.SemiBold)
                            if (item.seenAs.isNotBlank() && !item.seenAs.equals(food.name, ignoreCase = true)) Hint("seen as ${item.seenAs}")
                        }
                        DraftItem.KIND_ESTIMATE -> {
                            Text(item.seenAs, fontWeight = FontWeight.SemiBold)
                            Hint("Not in the food list: AI estimate (${fmt0(item.estimate?.kcal)} kcal per 100 g). Tap to pick a food instead.", Amber)
                        }
                        DraftItem.KIND_QUICK -> {
                            Text(item.seenAs, fontWeight = FontWeight.SemiBold)
                            Hint("Quick add: your totals. Tap to change.")
                        }
                        else -> {
                            Text(item.seenAs, fontWeight = FontWeight.SemiBold)
                            Hint("No values: tap to pick a food.", Chilli)
                        }
                    }
                    item.addonFor?.let { Hint("on $it (from your hint)") }
                }
                if (item.aiQty != null) UnsureTag(item.confidence)
                IconButton(onClick = { vm.removeItem(item.key) }, modifier = Modifier.testTag("delete-$i")) { Icon(Icons.Filled.Delete, "Remove", tint = Quiet) }
            }
            if (kind == DraftItem.KIND_QUICK) {
                Text("${fmt0(n?.kcal)} kcal · ${fmt1(n?.protein)} g protein", Modifier.padding(end = 8.dp), color = Quiet)
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { vm.updateItem(item.key) { it.stepped(-1.0) } }, modifier = Modifier.size(36.dp).testTag("minus-$i")) { Icon(Icons.Filled.Remove, "Less") }
                Text(qtyText(item.qty), Modifier.width(52.dp).testTag("qty-$i"), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                FilledTonalIconButton(onClick = { vm.updateItem(item.key) { it.stepped(+1.0) } }, modifier = Modifier.size(36.dp).testTag("plus-$i")) { Icon(Icons.Filled.Add, "More") }
                Spacer(Modifier.width(8.dp))
                val choices = food?.unitChoices() ?: listOfNotNull(item.aiUnit?.let(Units::normalize), "g").distinct()
                UnitMenu(i, item, choices) { u ->
                    vm.updateItem(item.key) {
                        it.copy(unit = u, qty = if (u == "g") Math.round(grams ?: 100.0).toDouble() else if (u == it.aiUnit) (it.aiQty ?: 1.0) else 1.0, manualGrams = null)
                    }
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 8.dp)) {
                    Text("${fmt0(grams)} g", fontWeight = FontWeight.Medium)
                    Text(if (n != null) "${fmt0(n.kcal)} kcal · ${fmt1(n.protein)} g P" else "no values", color = Quiet, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (kind == DraftItem.KIND_FOOD && item.gramsSource(db, p) == "model") {
                Hint("No weight for '${item.unit}' on this food: using the AI's ${fmt0(grams)} g. Pick another unit to fix.", Chilli)
            }
            if (test && kind != DraftItem.KIND_QUICK) {
                var text by remember(item.key) { mutableStateOf(item.weighedG?.let { qtyText(it) } ?: "") }
                OutlinedTextField(
                    value = text,
                    onValueChange = { v ->
                        text = v.filter { it.isDigit() || it == '.' }.take(6)
                        vm.updateItem(item.key) { it.copy(weighedG = text.toDoubleOrNull()?.takeIf { g -> g > 0 }) }
                    },
                    label = { Text("Weighed g (kitchen scale)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().padding(end = 8.dp, top = 6.dp).testTag("weighed-$i"),
                )
            }
        }
    }
    if (editQuick) {
        QuickAddDialog(initialName = item.seenAs, initial = item.fixed, onDismiss = { editQuick = false }) { name, nn ->
            vm.updateItem(item.key) { it.copy(seenAs = name, fixed = nn) }
            editQuick = false
        }
    }
}

@Composable
private fun UnitMenu(i: Int, item: DraftItem, choices: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("unit-$i")) { Text(item.unit) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { u -> DropdownMenuItem(text = { Text(u) }, onClick = { open = false; onPick(u) }, modifier = Modifier.testTag("unit-$i-$u")) }
        }
    }
}
