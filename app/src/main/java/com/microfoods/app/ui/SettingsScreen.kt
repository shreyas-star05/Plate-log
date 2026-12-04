package com.microfoods.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.microfoods.app.AppVm
import com.microfoods.app.BuildConfig
import com.microfoods.app.CheckLine
import com.microfoods.core.Accuracy
import com.microfoods.core.AppData
import com.microfoods.core.Gemini
import com.microfoods.core.Portions

/** Foods whose one-piece weight you can set from your own kitchen. */
private val PIECE_FOODS = listOf("chapati" to "Chapati", "thepla" to "Thepla", "pav" to "Pav", "egg_boiled" to "Egg", "omelette" to "Omelette")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppVm, data: AppData) {
    val host = rememberMessages(vm)
    val focus = LocalFocusManager.current
    val s = data.settings
    var key by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var endpoint by remember { mutableStateOf(s.endpoint) }
    var token by remember { mutableStateOf(s.token) }
    var katori by remember { mutableStateOf(qtyText(s.portions.katoriMl)) }
    var dayEnd by remember { mutableStateOf(s.portions.dayEndHour.toString()) }
    var kcal by remember { mutableStateOf(qtyText(s.kcalTarget)) }
    var protein by remember { mutableStateOf(qtyText(s.proteinTarget)) }
    val pieces = remember { PIECE_FOODS.associate { (id, _) -> id to mutableStateOf(s.portions.pieceG[id]?.let(::qtyText) ?: "") } }

    fun current() = vm.data.value.settings.copy(
        endpoint = endpoint.trim(), token = token.trim(),
        kcalTarget = kcal.toDoubleOrNull()?.takeIf { it in 800.0..6000.0 } ?: s.kcalTarget,
        proteinTarget = protein.toDoubleOrNull()?.takeIf { it in 20.0..400.0 } ?: s.proteinTarget,
        portions = Portions(
            katoriMl = katori.toDoubleOrNull()?.takeIf { it in 30.0..1000.0 } ?: s.portions.katoriMl,
            pieceG = pieces.mapNotNull { (id, v) -> v.value.toDoubleOrNull()?.takeIf { it > 0 }?.let { id to it } }.toMap(),
            dayEndHour = dayEnd.toIntOrNull()?.coerceIn(0, 8) ?: s.portions.dayEndHour,
        ),
    )

    // whatever you typed is kept when you leave the screen, Save tapped or not
    DisposableEffect(Unit) { onDispose { vm.saveSettings(current()) } }

    Scaffold(
        containerColor = Paper,
        topBar = { TopAppBar(title = { Text("Settings") }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)) },
        bottomBar = { BottomTabs(vm) },
        snackbarHost = { SnackbarHost(host, Modifier.imePadding()) },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()).testTag("settings-list"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ------------------------------------------------ Gemini
            Section("1. Gemini key (reads your photos)")
            Text(
                if (s.hasGeminiKey) "A key is saved, encrypted on this phone. Paste a new one to replace it."
                else "Free, no card needed: open aistudio.google.com/app/apikey, sign in, tap Create API key, copy it and paste it here. Keep it private.",
                color = Quiet, style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                key, { key = it.trim() }, label = { Text(if (s.hasGeminiKey) "Replace key (saved)" else "Gemini API key") }, singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { IconButton(onClick = { showKey = !showKey }) { Icon(if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (showKey) "Hide" else "Show") } },
                modifier = Modifier.fillMaxWidth().testTag("gemini-key"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        focus.clearFocus()
                        if (key.isNotBlank()) { vm.saveGeminiKey(key); key = "" }
                        vm.saveSettings(current()); vm.checkAll()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Leaf), modifier = Modifier.testTag("save-key"),
                ) { Text(if (key.isNotBlank()) "Save and test" else "Test") }
                ModelMenu(s.model) { m -> vm.saveSettings(vm.data.value.settings.copy(model = m)) }
            }
            if (s.hasGeminiKey) TextButton(onClick = { vm.saveGeminiKey(""); vm.message = "Key removed from this phone." }, modifier = Modifier.testTag("remove-key")) { Text("Remove the key", color = Chilli) }

            // ------------------------------------------------ Sheet
            Section("2. Google Sheet (optional copy)")
            Hint("Every meal is kept on the phone. With a Sheet, a copy goes there too and you get the Sunday report by email. Paste the web app link (ends in /exec) and the token from the script log. Type demo to try without a Sheet.")
            OutlinedTextField(endpoint, { endpoint = it.trim() }, label = { Text("Web app link") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("endpoint"))
            OutlinedTextField(token, { token = it.trim() }, label = { Text("Token") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag("token"))

            // ------------------------------------------------ check
            OutlinedButton(
                onClick = { focus.clearFocus(); vm.saveSettings(current()); vm.checkAll() },
                modifier = Modifier.fillMaxWidth().testTag("check-all"),
            ) { Text("Save and check connections") }
            if (vm.checks.isNotEmpty()) ChecksCard(vm.checks)
            if (vm.scriptVersion == 1) UpdateScriptCard()

            // ------------------------------------------------ kitchen
            Section("Your kitchen")
            Hint("Fill your katori with water and weigh it: grams of water = ml. Weigh one chapati as made at home.")
            NumberField("Katori size, ml", katori, "katori") { katori = it }
            PIECE_FOODS.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (id, label) ->
                        val v = pieces.getValue(id)
                        val default = vm.db.byId(id)?.units?.get("piece")
                        NumberField("$label, g each (default ${fmt0(default)})", v.value, "piece-$id", Modifier.weight(1f)) { v.value = it }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            NumberField("Day ends at (hour, 0-8)", dayEnd, "day-end") { dayEnd = it }

            Section("Targets")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField("kcal a day", kcal, "kcal-target", Modifier.weight(1f)) { kcal = it }
                NumberField("Protein g a day", protein, "protein-target", Modifier.weight(1f)) { protein = it }
            }
            Button(
                onClick = { focus.clearFocus(); vm.saveSettings(current()); vm.message = "Saved." },
                modifier = Modifier.fillMaxWidth().testTag("save-settings"), colors = ButtonDefaults.buttonColors(containerColor = Leaf),
            ) { Text("Save") }

            Section("Accuracy test")
            Row(
                Modifier.fillMaxWidth().toggleable(value = s.testMode, role = Role.Switch, onValueChange = { vm.saveSettings(current().copy(testMode = it)) }).testTag("test-mode"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Test mode")
                    Hint("Adds a weighed-grams box to every item and asks the AI twice (with and without your hint).")
                }
                Switch(checked = s.testMode, onCheckedChange = null)
            }
            AccuracyCard(Accuracy.report(data.meals))

            HorizontalDivider(Modifier.padding(top = 8.dp))
            Hint("Micro Foods ${BuildConfig.VERSION_NAME}. Food list ${vm.db.version}: ${vm.db.foods.size} foods (INDB recipes, UK CoFID and USDA basics, and yours).")
            Spacer(Modifier.padding(bottom = 32.dp))
        }
    }
}

@Composable
private fun ModelMenu(current: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("model")) { Text("Model: $current") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Gemini.MODELS.forEach { m ->
                DropdownMenuItem(text = { Text(m) }, onClick = { open = false; onPick(m) })
            }
        }
    }
}

@Composable
private fun ChecksCard(lines: List<CheckLine>) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth().testTag("checks")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            lines.forEach { l ->
                Row(verticalAlignment = Alignment.Top) {
                    when (l.ok) {
                        null -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Leaf)
                        true -> Icon(Icons.Filled.CheckCircle, "OK", tint = Leaf)
                        false -> Icon(Icons.Filled.Error, "Problem", tint = Chilli)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(l.title, fontWeight = FontWeight.SemiBold)
                        Text(l.detail, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateScriptCard() {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4DC)), modifier = Modifier.fillMaxWidth().testTag("update-script")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Update the Sheet script (5 minutes, once)", fontWeight = FontWeight.SemiBold)
            Text("1. Download MicroFoods-sheet-script.zip from the latest build on GitHub and open Code.gs.", style = MaterialTheme.typography.bodyMedium)
            Text("2. In your Sheet: Extensions > Apps Script. Select all in Code.gs, paste the new one, Save.", style = MaterialTheme.typography.bodyMedium)
            Text("3. Deploy > Manage deployments > pencil icon > Version: New version > Deploy. Same link, nothing to change here.", style = MaterialTheme.typography.bodyMedium)
            Text("4. If Google asks for permission, tick every box. The new script asks for less: no Drive, no outside requests.", style = MaterialTheme.typography.bodyMedium)
            Hint("Until then meals still reach the Sheet; only edits and deletes wait.")
        }
    }
}

@Composable
private fun AccuracyCard(r: Accuracy.Report) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth().testTag("accuracy")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${r.testMeals} of ${Accuracy.TARGET_MEALS} weighed meals", fontWeight = FontWeight.SemiBold)
            if (r.testMeals == 0) {
                Hint("Turn on test mode, weigh each item, and type the grams on the draft card. The report fills in here.")
                return@Column
            }
            Text("Foods named right in ${r.identified} of ${r.testMeals} meals (pass: 90%)", style = MaterialTheme.typography.bodyMedium)
            Row { Text("Median error", Modifier.weight(1.4f), color = Quiet); Text("item g", Modifier.weight(1f), color = Quiet); Text("meal kcal", Modifier.weight(1f), color = Quiet); Text("meal P", Modifier.weight(1f), color = Quiet); Text("day kcal", Modifier.weight(1f), color = Quiet) }
            HorizontalDivider()
            r.stats.forEach { m ->
                Row {
                    Text(m.method.label, Modifier.weight(1.4f), fontWeight = if (m.method == Accuracy.Method.CONFIRMED) FontWeight.SemiBold else FontWeight.Normal)
                    Text(Accuracy.pct(m.itemMedian), Modifier.weight(1f))
                    Text(Accuracy.pct(m.mealKcalMedian), Modifier.weight(1f))
                    Text(Accuracy.pct(m.mealProteinMedian), Modifier.weight(1f))
                    Text(Accuracy.pct(m.dayKcalMedian), Modifier.weight(1f))
                }
            }
            Text(
                when {
                    r.testMeals < Accuracy.TARGET_MEALS -> "Pass line: meal kcal and protein 20% or less, day 15% or less. ${Accuracy.TARGET_MEALS - r.testMeals} meals to go."
                    r.passes -> "PASS: the numbers after your fixes meet the line set in the spec."
                    else -> "FAIL: the numbers after your fixes miss the line set in the spec."
                },
                color = if (r.testMeals >= Accuracy.TARGET_MEALS && !r.passes) Chilli else Leaf, style = MaterialTheme.typography.bodyMedium,
            )
            if (r.worstFoods.isNotEmpty()) {
                Hint("AI's worst foods (photo + hint):")
                r.worstFoods.forEach { f ->
                    Text("${f.name}: off by ${Accuracy.pct(f.medianAbs)} (${if (f.bias >= 0) "over" else "under"} by ${Accuracy.pct(kotlin.math.abs(f.bias))}), ${f.n} weighed", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
