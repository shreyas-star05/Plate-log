package com.microfoods.app.ui

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.MonitorWeight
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
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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

/** Light or dark, for every colour below. Set once per screen draw by [PlateTheme]; a change redraws what reads it. */
object Look { var dark by mutableStateOf(false) }

private fun pick(light: Long, dark: Long) = if (Look.dark) Color(dark) else Color(light)
val Leaf get() = pick(0xFF2E6B4F, 0xFF7CC4A0)
val OnLeaf get() = pick(0xFFFFFFFF, 0xFF0F2A1D)
val Turmeric get() = pick(0xFFF2B33D, 0xFFE0A63A)
val Amber get() = pick(0xFF9A6400, 0xFFE9B765)
val Chilli get() = pick(0xFFB3412E, 0xFFF0917F)
val Blue get() = pick(0xFF3D6FA8, 0xFF7FB0E6)
val Paper get() = pick(0xFFF7F2EA, 0xFF141815)
val CardBg get() = pick(0xFFFFFFFF, 0xFF1E2420)
val Ink get() = pick(0xFF1F2420, 0xFFE8EDE9)
val Quiet get() = pick(0xFF5B655F, 0xFFA5B0A9)
val Track get() = pick(0xFFE4DCCF, 0xFF343C37)
val TintAmber get() = pick(0xFFFFF4DC, 0xFF3A2F17)
val TintRed get() = pick(0xFFFBE9E5, 0xFF3F2420)
val TintLeaf get() = pick(0xFFEEF4F0, 0xFF22302A)

@Composable
fun PlateTheme(look: String = "auto", content: @Composable () -> Unit) {
    val dark = when (look) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    if (Look.dark != dark) Look.dark = dark
    val activity = LocalActivity.current as? ComponentActivity
    // clock and battery icons follow the app's look, not the phone's
    LaunchedEffect(dark) {
        val none = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(none) else SystemBarStyle.light(none, none)
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    val base = if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = Leaf, onPrimary = OnLeaf, secondary = Turmeric, background = Paper, surface = CardBg,
            onBackground = Ink, onSurface = Ink, onSurfaceVariant = Quiet, surfaceVariant = pick(0xFFEDE6DA, 0xFF2A322D), error = Chilli,
            secondaryContainer = pick(0xFFD9EADF, 0xFF2C3F35), onSecondaryContainer = Ink,
            surfaceContainerHigh = pick(0xFFFBF8F3, 0xFF262D28), surfaceContainer = CardBg, surfaceContainerHighest = pick(0xFFF1EBE0, 0xFF2F3732),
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

/** The five tabs along the bottom. */
@Composable
fun BottomTabs(vm: AppVm) {
    NavigationBar(containerColor = CardBg) {
        listOf(
            Triple(Tab.DIARY, "Diary", Icons.Filled.Today),
            Triple(Tab.BODY, "Body", Icons.Filled.MonitorWeight),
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

/** A small bar for one macro: name, value of target, bar. */
@Composable
fun MacroBar(label: String, value: Double, target: Double, unit: String = "g", limit: Boolean = false, modifier: Modifier = Modifier) {
    val share = if (target > 0) (value / target).toFloat() else 0f
    // going over matters for fat and carbs; more protein or fibre is fine
    val over = limit && share > 1.1f
    Column(modifier.fillMaxWidth()) {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("${fmt0(value)} / ${fmt0(target)} $unit", style = MaterialTheme.typography.bodyMedium, color = if (over) Chilli else Quiet)
        }
        Spacer(Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { share.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (over) Chilli else Leaf, trackColor = Track, drawStopIndicator = {},
        )
    }
}

/** kcal as a ring, with what is left (or over) in the middle. */
@Composable
fun KcalRing(kcal: Double, target: Double, modifier: Modifier = Modifier) {
    val share = if (target > 0) (kcal / target).toFloat() else 0f
    val left = target - kcal
    val over = share > 1.0f
    val color = if (share > 1.1f) Chilli else Leaf
    val track = Track
    Box(modifier.size(124.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(124.dp)) {
            val w = 11.dp.toPx()
            val s = Size(size.width - w, size.height - w)
            drawArc(track, 0f, 360f, false, Offset(w / 2, w / 2), s, style = Stroke(w))
            if (share > 0) drawArc(color, -90f, 360f * share.coerceAtMost(1f), false, Offset(w / 2, w / 2), s, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(fmt0(kotlin.math.abs(left)), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = if (over) Chilli else Ink)
            Text(if (over) "kcal over" else "kcal left", style = MaterialTheme.typography.bodySmall, color = Quiet)
        }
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
fun TextDialog(title: String, label: String, initial: String, number: Boolean, tag: String, max: Int = 40, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    val keyboard = LocalSoftwareKeyboardController.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (number) NumberField(label, v, tag) { v = it }
            else OutlinedTextField(v, { v = it.take(max) }, label = { Text(label) }, singleLine = max <= 40, modifier = Modifier.fillMaxWidth().testTag(tag))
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
