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
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.SoupKitchen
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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.microfoods.app.AppVm
import com.microfoods.app.LabelForm
import com.microfoods.app.Photos
import com.microfoods.app.Scanner
import com.microfoods.core.AppData
import com.microfoods.core.Coach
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
    var recipeOpen by remember { mutableStateOf(false) }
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
                Hint("Scan the barcode, or photograph the nutrition table. Check the numbers once; after that the food is in your list.")
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { Scanner.scan(ctx, vm::barcode) { vm.message = it } }, enabled = !vm.labelBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = Leaf), modifier = Modifier.weight(1f).testTag("foods-barcode"),
                    ) { Icon(Icons.Filled.QrCodeScanner, null); Text(" Barcode") }
                    OutlinedButton(onClick = { recipeOpen = true }, enabled = !vm.labelBusy, modifier = Modifier.weight(1f).testTag("recipe")) {
                        Icon(Icons.Filled.SoupKitchen, null); Text(" My recipe")
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { val f = Photos.newFile(ctx); pending = f; camera.launch(Photos.uriFor(ctx, f)) },
                        enabled = !vm.labelBusy, modifier = Modifier.weight(1f).testTag("scan-label"),
                    ) { Icon(Icons.Filled.CameraAlt, null); Text(" Label") }
                    OutlinedButton(
                        onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !vm.labelBusy, modifier = Modifier.weight(1f).testTag("scan-gallery"),
                    ) { Icon(Icons.Filled.PhotoLibrary, null); Text(" Gallery") }
                    OutlinedButton(onClick = { vm.label = LabelForm() }, enabled = !vm.labelBusy, modifier = Modifier.weight(1f).testTag("type-label")) {
                        Icon(Icons.Filled.EditNote, null); Text(" Type")
                    }
                }
            }
            if (vm.labelBusy) item { BusyRow("Working on it...") }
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

    if (recipeOpen) RecipeDialog(onDismiss = { recipeOpen = false }) { recipeOpen = false; vm.recipe(it) }
    shown?.let { f ->
        AlertDialog(
            onDismissRequest = { shown = null },
            confirmButton = { TextButton(onClick = { shown = null }) { Text("Close") } },
            title = { Text(f.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Per 100 g: ${fmt0(f.per100.kcal)} kcal, protein ${fmt1(f.per100.protein)} g, carbs ${fmt1(f.per100.carbs)} g, fat ${fmt1(f.per100.fat)} g, fibre ${fmt1(f.per100.fibre)} g")
                    if (f.units.isNotEmpty()) Text("Portions: " + f.units.entries.joinToString(", ") { "1 ${it.key} = ${fmt0(it.value)} g" })
                    val mic = Coach.MICROS.mapNotNull { m -> f.micros[m.key]?.takeIf { it > 0 }?.let { "${m.label} ${fmt1(it)} ${m.unit}" } }
                    if (mic.isNotEmpty()) Text(mic.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                    if (f.aliases.isNotEmpty()) Hint("Also called: " + f.aliases.take(6).joinToString(", "))
                    Hint("Source: ${f.source}")
                }
            },
        )
    }
}

@Composable
fun BusyRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(22.dp), color = Leaf); Spacer(Modifier.width(10.dp)); Text(text)
    }
}

/** Ingredients and servings in your own words; the AI works out the dish. */
@Composable
private fun RecipeDialog(onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("My recipe") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("List the ingredients with amounts and how many servings it makes. It becomes one food you can log by serving.")
                OutlinedTextField(v, { v = it.take(1200) }, placeholder = { Text("Matki usal: 200 g matki, 2 tbsp oil, 2 onions, 1 tomato. Makes 4 katori") }, minLines = 4, modifier = Modifier.fillMaxWidth().testTag("recipe-text"))
            }
        },
        confirmButton = { TextButton(onClick = { onOk(v) }, enabled = v.isNotBlank(), modifier = Modifier.testTag("recipe-ok")) { Text("Work it out") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The food being added: check, correct, save. Shown on Foods, and on the meal card when you scan while logging. */
@Composable
fun LabelFormCard(vm: AppVm, form: LabelForm) {
    fun t(x: Double?) = x?.let(::qtyText) ?: ""
    var name by remember(form) { mutableStateOf(form.name) }
    var kcal by remember(form) { mutableStateOf(t(form.per100?.kcal)) }
    var protein by remember(form) { mutableStateOf(t(form.per100?.protein)) }
    var carbs by remember(form) { mutableStateOf(t(form.per100?.carbs)) }
    var fat by remember(form) { mutableStateOf(t(form.per100?.fat)) }
    var fibre by remember(form) { mutableStateOf(t(form.per100?.fibre)) }
    // a label's serving of whey is a scoop; anything from a barcode or recipe is a serving
    val asServing = form.source != "My label" || (form.per100 != null && form.per100.protein < 40)
    var scoop by remember(form) { mutableStateOf(if (asServing) "" else t(form.servingG)) }
    var serving by remember(form) { mutableStateOf(if (asServing) t(form.servingG) else "") }
    var piece by remember(form) { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending
        if (ok && f != null && f.length() > 0) vm.scanLabel(f) else f?.delete()
        pending = null
    }
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.testTag("label-form")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (form.fromScan) "Check these numbers" else "Add a food", fontWeight = FontWeight.SemiBold)
            Hint(form.note.ifEmpty { "Values per 100 g, as printed. A serving or scoop in grams lets you log \"1 serving\"." })
            if (!form.fromScan) OutlinedButton(
                onClick = { val f = Photos.newFile(ctx); pending = f; camera.launch(Photos.uriFor(ctx, f)) }, enabled = !vm.labelBusy, modifier = Modifier.fillMaxWidth().testTag("label-photo"),
            ) { Icon(Icons.Filled.CameraAlt, null); Text("  Photograph the nutrition table") }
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
                NumberField("Serving, g", serving, "label-serving", Modifier.weight(1f)) { serving = it }
                NumberField("Scoop, g", scoop, "label-scoop", Modifier.weight(1f)) { scoop = it }
                NumberField("Piece, g", piece, "label-piece", Modifier.weight(1f)) { piece = it }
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
                        vm.addLabelFood(Food.fromLabel(id, name.trim(), n, pieceG = piece.toDoubleOrNull(), scoopG = scoop.toDoubleOrNull(), servingG = serving.toDoubleOrNull(), source = form.source, barcode = form.barcode))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Leaf), modifier = Modifier.testTag("label-add"),
                ) { Text("Add to my foods") }
                TextButton(onClick = { focus.clearFocus(); vm.label = null }) { Text("Cancel") }
            }
        }
    }
}
