package com.microfoods.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.microfoods.app.AppVm
import com.microfoods.app.LabelForm
import com.microfoods.app.Photos
import com.microfoods.core.AppData
import com.microfoods.core.Food
import com.microfoods.core.Nutrients
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodsScreen(vm: AppVm, data: AppData) {
    val host = rememberMessages(vm)
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    var q by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf<Food?>(null) }
    var pending by remember { mutableStateOf<File?>(null) }
    val db = vm.db
    val results = remember(q, db.foods.size) { if (q.isBlank()) emptyList() else db.search(q, 25, prefer = data.recentFoods) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending
        if (ok && f != null && f.length() > 0) vm.scanLabel(f) else f?.delete()
        pending = null
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) runCatching { Photos.copyIn(ctx, uri) }.onSuccess(vm::scanLabel).onFailure { vm.message = "Could not read that photo." }
    }

    Scaffold(
        containerColor = Paper,
        topBar = { TopAppBar(title = { Text("Foods") }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)) },
        bottomBar = { BottomTabs(vm) },
        snackbarHost = { SnackbarHost(host, Modifier.imePadding()) },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).testTag("foods-list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Section("Add a packaged food")
                Hint("Whey, oats, a biscuit pack: photograph the nutrition table and check the numbers. It then shows up when you pick foods.")
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { val f = Photos.newFile(ctx); pending = f; camera.launch(Photos.uriFor(ctx, f)) },
                        enabled = !vm.labelBusy, colors = ButtonDefaults.buttonColors(containerColor = Leaf), modifier = Modifier.weight(1f).testTag("scan-label"),
                    ) { Icon(Icons.Filled.CameraAlt, null); Text(" Scan") }
                    OutlinedButton(
                        onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !vm.labelBusy, modifier = Modifier.weight(1f).testTag("scan-gallery"),
                    ) { Icon(Icons.Filled.PhotoLibrary, null); Text(" Gallery") }
                    OutlinedButton(onClick = { vm.label = LabelForm() }, enabled = !vm.labelBusy, modifier = Modifier.weight(1f).testTag("type-label")) {
                        Icon(Icons.Filled.EditNote, null); Text(" Type")
                    }
                }
            }
            if (vm.labelBusy) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Leaf); Spacer(Modifier.width(10.dp)); Text("Reading the label...")
                }
            }
            vm.label?.let { form -> item(key = "label-form") { LabelFormCard(vm, form) } }

            if (data.customFoods.isNotEmpty()) {
                item { Section("My foods") }
                items(data.customFoods, key = { "my-" + it.id }) { f ->
                    Row(Modifier.fillMaxWidth().clickable { shown = f }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(f.name, fontWeight = FontWeight.Medium)
                            Hint("${fmt0(f.per100.kcal)} kcal · ${fmt1(f.per100.protein)} g protein per 100 g" + (f.units["scoop"]?.let { " · scoop ${fmt0(it)} g" } ?: "") + (f.units["piece"]?.let { " · piece ${fmt0(it)} g" } ?: ""))
                        }
                        IconButton(onClick = { vm.removeFood(f.id) }, modifier = Modifier.testTag("remove-${f.id}")) { Icon(Icons.Filled.Delete, "Remove ${f.name}", tint = Quiet) }
                    }
                    HorizontalDivider()
                }
            }

            if (data.favourites.isNotEmpty()) {
                item { Section("Favourite meals") }
                items(data.favourites, key = { "fav-" + it.id }) { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Star, null, tint = Turmeric)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(f.name, fontWeight = FontWeight.Medium)
                            Hint(f.items.joinToString(", ") { it.seenAs })
                        }
                        TextButton(onClick = { vm.startMeal(); vm.logFavourite(f) }) { Text("Log") }
                        IconButton(onClick = { vm.deleteFavourite(f.id) }) { Icon(Icons.Filled.Delete, "Remove favourite", tint = Quiet) }
                    }
                    HorizontalDivider()
                }
            }

            item {
                Section("Look up a food")
                Hint("${db.foods.size} foods: Indian recipes from INDB, basics from UK and USDA tables, and yours.")
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("misal, poha, paneer, banana...") }, modifier = Modifier.fillMaxWidth().testTag("lookup"))
            }
            items(results, key = { "r-" + it.id }) { f ->
                Column(Modifier.fillMaxWidth().clickable { focus.clearFocus(); shown = f }.padding(vertical = 8.dp)) {
                    Text(f.name, fontWeight = FontWeight.Medium)
                    Hint("${fmt0(f.per100.kcal)} kcal · ${fmt1(f.per100.protein)} g protein per 100 g · ${if (f.custom) "your food" else f.source}")
                }
                HorizontalDivider()
            }
            if (q.isNotBlank() && results.isEmpty()) item { Hint("Not in the list. When you log it, the AI gives its own estimate (marked), or add it here from its label.") }
        }
    }

    shown?.let { f ->
        AlertDialog(
            onDismissRequest = { shown = null },
            confirmButton = { TextButton(onClick = { shown = null }) { Text("Close") } },
            title = { Text(f.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Per 100 g: ${fmt0(f.per100.kcal)} kcal, protein ${fmt1(f.per100.protein)} g, carbs ${fmt1(f.per100.carbs)} g, fat ${fmt1(f.per100.fat)} g, fibre ${fmt1(f.per100.fibre)} g")
                    if (f.units.isNotEmpty()) Text("Portions: " + f.units.entries.joinToString(", ") { "1 ${it.key} = ${fmt0(it.value)} g" })
                    if (f.aliases.isNotEmpty()) Hint("Also called: " + f.aliases.take(6).joinToString(", "))
                    Hint("Source: ${if (f.custom) "your label" else f.source}")
                }
            },
        )
    }
}

@Composable
private fun LabelFormCard(vm: AppVm, form: LabelForm) {
    fun t(x: Double?) = x?.let(::qtyText) ?: ""
    var name by remember(form) { mutableStateOf(form.name) }
    var kcal by remember(form) { mutableStateOf(t(form.per100?.kcal)) }
    var protein by remember(form) { mutableStateOf(t(form.per100?.protein)) }
    var carbs by remember(form) { mutableStateOf(t(form.per100?.carbs)) }
    var fat by remember(form) { mutableStateOf(t(form.per100?.fat)) }
    var fibre by remember(form) { mutableStateOf(t(form.per100?.fibre)) }
    var scoop by remember(form) { mutableStateOf(t(form.servingG)) }
    var piece by remember(form) { mutableStateOf("") }
    val focus = LocalFocusManager.current
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.testTag("label-form")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (form.fromScan) "Check what the AI read" else "Type the label", fontWeight = FontWeight.SemiBold)
            Hint("Values per 100 g, as printed. One scoop or serving in grams lets you log '1 scoop'.")
            OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("label-name"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("kcal", kcal, "label-kcal", Modifier.weight(1f)) { kcal = it }
                NumberField("Protein g", protein, "label-protein", Modifier.weight(1f)) { protein = it }
                NumberField("Carbs g", carbs, "label-carbs", Modifier.weight(1f)) { carbs = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Fat g", fat, "label-fat", Modifier.weight(1f)) { fat = it }
                NumberField("Fibre g", fibre, "label-fibre", Modifier.weight(1f)) { fibre = it }
                Spacer(Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Scoop or serving, g", scoop, "label-scoop", Modifier.weight(1f)) { scoop = it }
                NumberField("One piece, g", piece, "label-piece", Modifier.weight(1f)) { piece = it }
            }
            val n = kcal.toDoubleOrNull()?.let { k -> Nutrients(k, protein.toDoubleOrNull() ?: 0.0, carbs.toDoubleOrNull() ?: 0.0, fat.toDoubleOrNull() ?: 0.0, fibre.toDoubleOrNull() ?: 0.0) }
            if (n != null && n.kcal > 0) {
                val atw = 4 * n.protein + 4 * n.carbs + 9 * n.fat + 2 * n.fibre
                if (atw > 0 && kotlin.math.abs(atw - n.kcal) / n.kcal > 0.2) Hint("Check: protein, carbs and fat add up to ${fmt0(atw)} kcal, not ${fmt0(n.kcal)}.", Chilli)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        focus.clearFocus()
                        if (name.isBlank() || n == null || n.kcal <= 0) { vm.message = "A name and kcal are needed."; return@Button }
                        val id = "my_" + name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                        vm.addLabelFood(Food.fromLabel(id, name.trim(), n, pieceG = piece.toDoubleOrNull(), scoopG = scoop.toDoubleOrNull()))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Leaf), modifier = Modifier.testTag("label-add"),
                ) { Text("Add to my foods") }
                TextButton(onClick = { focus.clearFocus(); vm.label = null }) { Text("Cancel") }
            }
        }
    }
}
