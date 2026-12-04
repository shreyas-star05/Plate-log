package com.microfoods.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.microfoods.app.AppVm
import com.microfoods.app.Tab
import com.microfoods.core.Food
import com.microfoods.core.FoodDb
import com.microfoods.core.Nutrients

val Leaf = Color(0xFF2E6B4F)
val Turmeric = Color(0xFFF2B33D)
val Amber = Color(0xFF9A6400)
val Chilli = Color(0xFFB3412E)
val Paper = Color(0xFFF7F2EA)
val Ink = Color(0xFF1F2420)
val Quiet = Color(0xFF66706A)
val Track = Color(0xFFE4DCCF)

@Composable
fun PlateTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Leaf, onPrimary = Color.White, secondary = Turmeric, background = Paper, surface = Color.White,
            onBackground = Ink, onSurface = Ink, surfaceVariant = Color(0xFFEDE6DA), error = Chilli,
            secondaryContainer = Color(0xFFD9EADF), onSecondaryContainer = Ink,
        ),
        content = content,
    )
}

private val LocalMessages = staticCompositionLocalOf<SnackbarHostState?> { null }

/**
 * One message line for the whole app, above every screen. It must outlive screen changes: a message set while
 * the screen changes (Confirm -> diary) was lost when each screen had its own (0.2 test run 1). Keyed on Unit, so
 * clearing the message cannot cancel the snackbar showing it (that bug hid every message in build 4).
 */
@Composable
fun MessageHost(vm: AppVm, content: @Composable () -> Unit) {
    val host = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        var showing: Job? = null
        snapshotFlow { vm.message }.collect { m ->
            if (m != null) {
                vm.message = null
                showing?.cancel()   // the newest message replaces the one on screen
                showing = launch { host.showSnackbar(m, withDismissAction = true) }
            }
        }
    }
    CompositionLocalProvider(LocalMessages provides host) { content() }
}

/** The app-wide message line, for a screen's Scaffold. */
@Composable
fun rememberMessages(@Suppress("UNUSED_PARAMETER") vm: AppVm): SnackbarHostState = LocalMessages.current ?: remember { SnackbarHostState() }

fun fmt0(x: Double?): String = if (x == null) "-" else "%,d".format(Math.round(x))
fun fmt1(x: Double?): String = if (x == null) "-" else "%.1f".format(x)
fun qtyText(q: Double): String = if (q == Math.floor(q)) q.toLong().toString() else "%.1f".format(q)

/** The four tabs along the bottom. */
@Composable
fun BottomTabs(vm: AppVm) {
    NavigationBar(containerColor = Color.White) {
        listOf(
            Triple(Tab.DIARY, "Diary", Icons.Filled.Today),
            Triple(Tab.WEEK, "Week", Icons.Filled.BarChart),
            Triple(Tab.FOODS, "Foods", Icons.Filled.Restaurant),
            Triple(Tab.SETTINGS, "Settings", Icons.Filled.Settings),
        ).forEach { (t, label, icon) ->
            NavigationBarItem(
                selected = vm.tab == t, onClick = { vm.tab = t },
                icon = { Icon(icon, null) }, label = { Text(label) },
                modifier = Modifier.testTag("tab-${t.name.lowercase()}"),
                colors = NavigationBarItemDefaults.colors(selectedIconColor = Leaf, selectedTextColor = Leaf),
            )
        }
    }
}

/** A labelled bar: value against target. */
@Composable
fun TargetBar(label: String, value: Double, target: Double, unit: String, modifier: Modifier = Modifier) {
    val share = if (target > 0) (value / target).toFloat() else 0f
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Quiet, modifier = Modifier.width(72.dp))
            Text(fmt0(value), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(" / ${fmt0(target)} $unit", style = MaterialTheme.typography.bodyMedium, color = Quiet)
            Spacer(Modifier.weight(1f))
            Text("${Math.round(share * 100)}%", style = MaterialTheme.typography.labelLarge, color = if (share > 1.1f) Chilli else Quiet)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { share.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = if (share > 1.1f) Chilli else Leaf,
            trackColor = Track,
            drawStopIndicator = {},
        )
    }
}

/** Shown only when the AI was unsure of a line: the one worth a second look. */
@Composable
fun UnsureTag(c: Double) {
    if (c < 0.5) Text("AI unsure", color = Chilli, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 4.dp))
}

@Composable
fun Section(t: String, modifier: Modifier = Modifier) {
    Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = modifier.padding(top = 8.dp))
}

@Composable
fun Hint(t: String, color: Color = Quiet) {
    Text(t, color = color, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun NumberField(label: String, value: String, tag: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { v -> onChange(v.filter { it.isDigit() || it == '.' }.take(7)) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = modifier.fillMaxWidth().testTag(tag),
    )
}

/** Totals you know: a restaurant thali, a packed snack. kcal is needed, the rest is optional. */
@Composable
fun QuickAddDialog(initialName: String = "", initial: Nutrients? = null, onDismiss: () -> Unit, onAdd: (String, Nutrients) -> Unit) {
    fun t(x: Double?) = x?.takeIf { it > 0 }?.let(::qtyText) ?: ""
    var name by remember { mutableStateOf(initialName) }
    var kcal by remember { mutableStateOf(t(initial?.kcal)) }
    var protein by remember { mutableStateOf(t(initial?.protein)) }
    var carbs by remember { mutableStateOf(t(initial?.carbs)) }
    var fat by remember { mutableStateOf(t(initial?.fat)) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick add") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("For food you know the totals of (a menu, a packet). Only kcal is needed.")
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("What (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("quick-name"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("kcal", kcal, "quick-kcal", Modifier.weight(1f)) { kcal = it }
                    NumberField("Protein g", protein, "quick-protein", Modifier.weight(1f)) { protein = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Carbs g", carbs, "quick-carbs", Modifier.weight(1f)) { carbs = it }
                    NumberField("Fat g", fat, "quick-fat", Modifier.weight(1f)) { fat = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    focus.clearFocus(); keyboard?.hide()
                    val k = kcal.toDoubleOrNull() ?: 0.0
                    val p = protein.toDoubleOrNull() ?: 0.0
                    if (k <= 0 && p <= 0) return@TextButton
                    onAdd(name.trim().ifEmpty { "Quick add" }, Nutrients(k, p, carbs.toDoubleOrNull() ?: 0.0, fat.toDoubleOrNull() ?: 0.0, 0.0))
                },
                enabled = (kcal.toDoubleOrNull() ?: 0.0) > 0 || (protein.toDoubleOrNull() ?: 0.0) > 0,
                modifier = Modifier.testTag("quick-add"),
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = { focus.clearFocus(); keyboard?.hide(); onDismiss() }) { Text("Cancel") } },
    )
}

/** One text field in a dialog: a favourite's name, a weight. */
@Composable
fun TextDialog(title: String, label: String, initial: String, number: Boolean, tag: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    val keyboard = LocalSoftwareKeyboardController.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (number) NumberField(label, v, tag) { v = it }
            else OutlinedTextField(v, { v = it.take(40) }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag(tag))
        },
        confirmButton = { TextButton(onClick = { keyboard?.hide(); onOk(v.trim()) }, modifier = Modifier.testTag("$tag-ok")) { Text("Save") } },
        dismissButton = { TextButton(onClick = { keyboard?.hide(); onDismiss() }) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onOk, modifier = Modifier.testTag("confirm-ok")) { Text(ok, color = Chilli) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Search the food list: recent foods and your own come first. */
@Composable
fun FoodPicker(db: FoodDb, recent: List<String>, onDismiss: () -> Unit, onQuick: (() -> Unit)? = null, onPick: (Food) -> Unit) {
    var q by remember { mutableStateOf("") }
    val results = remember(q, db.foods.size) { db.search(q, 40, prefer = recent) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun close() { focus.clearFocus(); keyboard?.hide() }
    AlertDialog(
        onDismissRequest = { close(); onDismiss() },
        confirmButton = { TextButton(onClick = { close(); onDismiss() }) { Text("Close") } },
        dismissButton = {
            if (onQuick != null) TextButton(onClick = { close(); onQuick() }, modifier = Modifier.testTag("picker-quick")) { Text("Not listed? Quick add") }
        },
        title = { Text("Pick a food") },
        text = {
            Column {
                OutlinedTextField(
                    q, { q = it }, singleLine = true, placeholder = { Text("bhendi, varan, poli, kaju...") },
                    modifier = Modifier.fillMaxWidth().testTag("food-search"),
                )
                Spacer(Modifier.height(8.dp))
                if (q.isNotBlank() && results.isEmpty()) Hint("Nothing called '$q' in the ${db.foods.size} foods. Try another name, or use Quick add.")
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(results, key = { it.id }) { f ->
                        Column(Modifier.fillMaxWidth().clickable { close(); onPick(f) }.padding(vertical = 10.dp).testTag("food-${f.id}")) {
                            Text(f.name, fontWeight = FontWeight.Medium)
                            Hint("${fmt0(f.per100.kcal)} kcal · ${fmt1(f.per100.protein)} g protein per 100 g · ${if (f.custom) "your food" else f.source}")
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
    )
}
