package com.microfoods.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import com.microfoods.app.AppVm
import com.microfoods.app.Health
import com.microfoods.app.Photos
import com.microfoods.app.ScaleForm
import com.microfoods.core.AppData
import com.microfoods.core.Body
import com.microfoods.core.Energy
import com.microfoods.core.Metrics
import com.microfoods.core.TrendPoint
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val dMon = DateTimeFormatter.ofPattern("d MMM")
private fun signed(x: Double) = "%+.1f".format(x)

/** Weight, body composition, real calorie burn, gym and progress photos: glance at it once a week. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BodyScreen(vm: AppVm, data: AppData) {
    val host = rememberMessages(vm)
    Scaffold(
        containerColor = Paper,
        topBar = { TopAppBar(title = { Text("Body") }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)) },
        bottomBar = { BottomTabs(vm) },
        snackbarHost = { SnackbarHost(host, Modifier.imePadding()) },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).testTag("body-list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { WeightCard(vm, data) }
            item { CompositionCard(vm, data) }
            item { EnergyCard(vm, data) }
            item { GymCard(vm, data) }
            item { WatchCard(vm, data) }
            item { PhotosCard(vm, data) }
        }
    }
}

@Composable
private fun WeightCard(vm: AppVm, data: AppData) {
    val ctx = LocalContext.current
    val today = vm.today()
    val all = remember(data.days) { Body.trend(Body.weights(data)) }
    var range by rememberSaveable { mutableIntStateOf(90) }
    val shown = all.filter { range == 0 || !it.day.isBefore(today.minusDays(range.toLong())) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) runCatching { Photos.copyIn(ctx, uri) }.onSuccess(vm::scanScale).onFailure { vm.message = "Could not read that picture." }
    }
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.testTag("weight-card")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val last = all.lastOrNull()
            if (last == null) {
                Text("Weigh in with your Dr Trust scale", fontWeight = FontWeight.SemiBold)
                Hint("In the Dr Trust app, open the result, take a screenshot and share it to Micro Foods. Or pick the screenshot below. Once a week is enough.")
            } else {
                val goal = data.settings.goalWeight
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(fmt1(last.trend), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("trend-weight"))
                    Text(" kg trend", color = Quiet, modifier = Modifier.padding(bottom = 4.dp))
                    Spacer(Modifier.weight(1f))
                    Text("last ${fmt1(last.raw)} on ${last.day.format(dMon)}", color = Quiet, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp))
                }
                val first = all.first()
                val left = last.trend - goal
                if (kotlin.math.abs(left) < 0.5) Text("You are at your goal of ${qtyText(goal)} kg.", color = Leaf, fontWeight = FontWeight.Medium)
                else {
                    val total = first.trend - goal
                    val done = if (total != 0.0) ((first.trend - last.trend) / total).coerceIn(0.0, 1.0) else 0.0
                    LinearProgressIndicator(progress = { done.toFloat() }, modifier = Modifier.fillMaxWidth().height(6.dp), color = Leaf, trackColor = Track, drawStopIndicator = {})
                    Hint("${fmt1(kotlin.math.abs(left))} kg to your goal of ${qtyText(goal)} kg" + if (all.size > 1) " · ${signed(last.trend - first.trend)} kg since ${first.day.format(dMon)}" else "")
                }
                if (shown.size >= 2) TrendChart(shown, goal) else if (all.size >= 2) Hint("Only one weigh-in in this range.") else Hint("The chart starts with your second weigh-in.")
                if (all.size >= 2) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30 to "30 days", 90 to "90 days", 0 to "All").forEach { (d, t) -> FilterChip(selected = range == d, onClick = { range = d }, label = { Text(t) }) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = vm.busy == null,
                    colors = ButtonDefaults.buttonColors(containerColor = Leaf), modifier = Modifier.weight(1.3f).testTag("scale-photo"),
                ) { Icon(Icons.Filled.ImageSearch, null); Text("  Scale screenshot", maxLines = 1) }
                OutlinedButton(onClick = vm::openWeighIn, modifier = Modifier.weight(0.7f).testTag("scale-type")) { Text("Type it") }
            }
            vm.busy?.let { BusyRow(it) }
        }
    }
}

/** Dots are the readings, the line is the trend. Tap to read a day. */
@Composable
private fun TrendChart(points: List<TrendPoint>, goal: Double) {
    var picked by remember(points) { mutableStateOf<TrendPoint?>(null) }
    val lo0 = points.minOf { minOf(it.raw, it.trend) }
    val hi0 = points.maxOf { maxOf(it.raw, it.trend) }
    // the goal line shows only when it is near enough not to flatten the chart
    val showGoal = goal in (lo0 - 2.5)..(hi0 + 2.5)
    val lo = Math.floor((if (showGoal) minOf(lo0, goal) else lo0) - 0.3)
    val hi = Math.ceil((if (showGoal) maxOf(hi0, goal) else hi0) + 0.3)
    val x0 = points.first().day.toEpochDay()
    val span = maxOf(1L, points.last().day.toEpochDay() - x0)
    val text = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall.copy(color = Quiet, fontSize = 11.sp)
    val (leaf, quiet, grid, bg) = listOf(Leaf, Quiet, Track, CardBg)
    Column {
        val p = picked
        Hint(if (p == null) "Dots: weigh-ins. Line: the trend, with daily water swings smoothed out." else "${p.day.format(dMon)}: ${fmt1(p.raw)} kg, trend ${fmt1(p.trend)} kg")
        Canvas(
            Modifier.fillMaxWidth().height(170.dp).padding(top = 6.dp).testTag("trend-chart").pointerInput(points) {
                val leftPad = 34.dp.toPx()
                detectTapGestures { o ->
                    val day = x0 + (o.x - leftPad) / (size.width - leftPad - 8.dp.toPx()) * span
                    picked = points.minByOrNull { kotlin.math.abs(it.day.toEpochDay() - day) }
                }
            },
        ) {
            val left = 34.dp.toPx()
            val right = size.width - 8.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            val top = 6.dp.toPx()
            fun x(d: LocalDate) = left + (d.toEpochDay() - x0) / span.toFloat() * (right - left)
            fun y(v: Double) = (bottom - (v - lo) / (hi - lo) * (bottom - top)).toFloat()
            val step = maxOf(1, Math.ceil((hi - lo) / 4).toInt())
            var g = lo.toInt()
            while (g <= hi.toInt()) {
                drawLine(grid, Offset(left, y(g.toDouble())), Offset(right, y(g.toDouble())), 1.dp.toPx())
                val t = text.measure("$g", label)
                drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y(g.toDouble()) - t.size.height / 2))
                g += step
            }
            if (showGoal) {
                drawLine(quiet, Offset(left, y(goal)), Offset(right, y(goal)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
                val t = text.measure("goal", label)
                drawText(t, topLeft = Offset(right - t.size.width, y(goal) - t.size.height - 1.dp.toPx()))
            }
            val path = Path()
            points.forEachIndexed { i, q -> if (i == 0) path.moveTo(x(q.day), y(q.trend)) else path.lineTo(x(q.day), y(q.trend)) }
            drawPath(path, leaf, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            points.forEach { q ->
                drawCircle(bg, 5.dp.toPx(), Offset(x(q.day), y(q.raw)))
                drawCircle(if (q == p) leaf else quiet, (if (q == p) 5 else 3.5).toFloat().dp.toPx(), Offset(x(q.day), y(q.raw)))
            }
            val a = text.measure(points.first().day.format(dMon), label)
            drawText(a, topLeft = Offset(left, bottom + 3.dp.toPx()))
            val b = text.measure(points.last().day.format(dMon), label)
            drawText(b, topLeft = Offset(right - b.size.width, bottom + 3.dp.toPx()))
        }
    }
}

@Composable
private fun CompositionCard(vm: AppVm, data: AppData) {
    val today = vm.today()
    val rows = Metrics.BODY.mapNotNull { m -> Body.latest(data, m.key, today)?.let { m to it } }
    if (rows.isEmpty()) return
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.testTag("composition")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Body composition", fontWeight = FontWeight.SemiBold)
            rows.forEach { (m, v) ->
                // compared with about a month before the latest reading
                val before = Body.latest(data, m.key, v.first.minusDays(21))
                Row(Modifier.fillMaxWidth()) {
                    Text(m.label, Modifier.weight(1f))
                    Text(m.text(v.second), fontWeight = FontWeight.Medium)
                    Text(
                        if (before != null) "%+.${m.decimals}f since %s".format(v.second - before.second, before.first.format(dMon)) else "",
                        Modifier.width(118.dp), textAlign = TextAlign.End, color = Quiet, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Hint("A home scale guesses body fat from a small current: a glass of water can move it. Trust the direction over a month, not one reading.")
        }
    }
}

/** What you really burn, from your own food and weight. */
@Composable
private fun EnergyCard(vm: AppVm, data: AppData) {
    val today = vm.today()
    val e = remember(data.meals, data.days, today) { Body.energy(data, today) }
    val s = data.settings
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth().testTag("energy")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("What you really burn", fontWeight = FontWeight.SemiBold)
            when (e) {
                is Energy.NotYet -> {
                    Hint("Worked out from what you eat and how your weight moves, not from a formula or a watch. Still needed:")
                    e.missing.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    LinearProgressIndicator(progress = { e.done.toFloat() }, modifier = Modifier.fillMaxWidth().height(6.dp), color = Leaf, trackColor = Track, drawStopIndicator = {})
                }
                is Energy.Ready -> {
                    Text("About ${fmt0(e.maintenance.toDouble())} kcal a day", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Hint("You ate ${fmt0(e.avgIntake.toDouble())} a day on ${e.loggedDays} logged days while your weight moved ${signed(e.kgPerWeek)} kg a week (${e.readings} weigh-ins, ${e.spanDays} days). Meals you did not log make this look lower than it is.")
                    val kg = Body.trend(Body.weights(data)).last().trend
                    if (Body.looksUnderlogged(e.maintenance, kg, Body.latest(data, "bmr_kcal", today)?.second)) {
                        Text("That is too low to be true for your size, so some meals are probably not logged. No target advice until it adds up.", color = Amber)
                        return@Column
                    }
                    Body.weeksToGoal(kg, s.goalWeight, e.kgPerWeek)?.takeIf { it > 0 }?.let { w ->
                        Text("At this rate you reach ${qtyText(s.goalWeight)} kg around ${today.plusDays((w * 7).toLong()).format(DateTimeFormatter.ofPattern("MMMM yyyy"))}.")
                    }
                    val t = Body.suggestedTarget(e.maintenance, kg, s.goalWeight)
                    if (kotlin.math.abs(t - s.kcalTarget) >= 75) {
                        Text("For about half a kilo a week, eat around ${fmt0(t.toDouble())} kcal. Your target is ${fmt0(s.kcalTarget)}.")
                        OutlinedButton(onClick = { vm.setTarget(t) }, modifier = Modifier.testTag("apply-target")) { Text("Use $t kcal") }
                    } else Text("Your target of ${fmt0(s.kcalTarget)} kcal fits.", color = Leaf)
                }
            }
        }
    }
}

/** Gym without the bookkeeping: days this week, and an optional tap for what you trained. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GymCard(vm: AppVm, data: AppData) {
    val today = vm.today()
    val monday = AppVm.mondayOf(today)
    val n = Body.gymDays(data, monday)
    val note = data.dayNote(today.toString())
    val last = remember(data.days) { Body.lastTrained(data) }
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth().testTag("gym")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row {
                Text("Gym this week", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text("$n of ${data.settings.gymTarget}", color = if (n >= data.settings.gymTarget) Leaf else Quiet, fontWeight = FontWeight.Medium, modifier = Modifier.testTag("gym-count"))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                (0L..6L).forEach { i ->
                    val d = monday.plusDays(i)
                    val gym = data.dayNote(d.toString())?.dayType == "Gym"
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(if (gym) Leaf else Track)
                                .clickable(enabled = !d.isAfter(today)) { vm.setDayType(d, if (gym) null else "Gym") }.testTag("gym-day-$i"),
                            contentAlignment = Alignment.Center,
                        ) { if (gym) Icon(Icons.Filled.Check, "Gym", tint = OnLeaf, modifier = Modifier.size(18.dp)) }
                        Text("MTWTFSS"[i.toInt()].toString(), style = MaterialTheme.typography.labelSmall, color = if (d == today) Ink else Quiet)
                    }
                }
            }
            Hint(if (data.settings.watchOn) "Workouts on your watch tick these by themselves." else "Tap a day, or connect your watch below and it ticks them for you.")
            Text("Trained today (optional)", style = MaterialTheme.typography.labelLarge, color = Quiet)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Body.MUSCLES.forEach { m ->
                    val on = m in (note?.trained ?: emptyList())
                    val ago = last[m]?.let { (today.toEpochDay() - it.toEpochDay()).toInt() }
                    FilterChip(
                        selected = on, onClick = { vm.toggleTrained(today, m) }, modifier = Modifier.testTag("trained-$m"),
                        label = { Text(if (on || ago == null || ago <= 0) m else "$m · ${ago}d") },
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchCard(vm: AppVm, data: AppData) {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract(), vm::watchGranted)
    val today = vm.today()
    val week = (0L..6L).mapNotNull { data.dayNote(today.minusDays(it).toString()) }.filter { it.watch.isNotEmpty() }
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth().testTag("watch")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Watch, null, tint = Leaf); Spacer(Modifier.width(8.dp))
                Text("Galaxy Watch", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                if (data.settings.watchOn) TextButton(onClick = { vm.readWatch(30, loud = true) }, modifier = Modifier.testTag("watch-read")) { Text("Refresh") }
            }
            if (!data.settings.watchOn) {
                if (!Health.available(ctx)) Hint("Health Connect is not available on this phone.")
                else {
                    Hint("Steps, sleep and workouts from Samsung Health, read only. First, in Samsung Health: Settings > Health Connect, and allow it to share.")
                    OutlinedButton(onClick = { ask.launch(Health.PERMISSIONS) }, modifier = Modifier.testTag("watch-connect")) { Text("Connect") }
                }
            } else if (week.isEmpty()) Hint("Nothing in the last 7 days. In Samsung Health: Settings > Health Connect, allow it to share, then Refresh.")
            else {
                val t = data.dayNote(today.toString())?.watch ?: emptyMap()
                val rows = listOf(
                    Triple("Steps", "steps", { x: Double -> fmt0(x) }),
                    Triple("Sleep", "sleep_min", { x: Double -> "${(x / 60).toInt()} h ${(x % 60).toInt()} m" }),
                    Triple("Resting heart rate", "resting_hr", { x: Double -> "${fmt0(x)} bpm" }),
                    Triple("Workout", "workout_min", { x: Double -> "${fmt0(x)} min" }),
                )
                Row { Spacer(Modifier.weight(1f)); Hint("today"); Spacer(Modifier.width(24.dp)); Hint("7-day average") }
                rows.forEach { (label, key, show) ->
                    val xs = week.mapNotNull { it.watch[key] }
                    if (xs.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
                        Text(label, Modifier.weight(1f))
                        Text(t[key]?.let(show) ?: "-", Modifier.width(84.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Medium)
                        Text(show(xs.average()), Modifier.width(96.dp), textAlign = TextAlign.End, color = Quiet)
                    }
                }
            }
        }
    }
}

/** First and latest side by side. Kept in the app's private folder only. */
@Composable
private fun PhotosCard(vm: AppVm, data: AppData) {
    val ctx = LocalContext.current
    val list = data.days.filter { it.photo != null }.sortedBy { it.day }
    var from by remember(list.size) { mutableStateOf(list.firstOrNull()?.day) }
    var delete by remember { mutableStateOf<String?>(null) }
    val camera = remember { mutableStateOf<File?>(null) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = camera.value
        if (ok && f != null && f.length() > 0) vm.saveProgressPhoto(f) else f?.delete()
        camera.value = null
    }
    val dir = Photos.progressDir(ctx)
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth().testTag("photos")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Progress photos", fontWeight = FontWeight.SemiBold)
            Hint("Once a month, same place and light. They stay on this phone: not in your gallery, the Sheet, backups or the AI.")
            if (list.size >= 2) {
                val a = list.firstOrNull { it.day == from } ?: list.first()
                val b = list.last()
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(a, b).forEach { n ->
                        Column(Modifier.weight(1f)) {
                            val img = remember(n.photo) { Photos.thumb(File(dir, n.photo!!).path, 800)?.asImageBitmap() }
                            if (img != null) Image(img, "Photo of ${n.day}", Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                            Hint(LocalDate.parse(n.day).format(dMon) + (n.weightKg?.let { " · ${fmt1(it)} kg" } ?: ""))
                        }
                    }
                }
            }
            if (list.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.day }) { n ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val img = remember(n.photo) { Photos.thumb(File(dir, n.photo!!).path, 200)?.asImageBitmap() }
                        if (img != null) Image(img, "Compare from ${n.day}", Modifier.size(60.dp).clip(RoundedCornerShape(8.dp)).clickable { from = n.day }, contentScale = ContentScale.Crop)
                        TextButton(onClick = { delete = n.day }) { Text("Delete", style = MaterialTheme.typography.labelSmall, color = Quiet) }
                    }
                }
            }
            OutlinedButton(onClick = { val f = Photos.newFile(ctx); camera.value = f; take.launch(Photos.uriFor(ctx, f)) }, modifier = Modifier.testTag("photo-add")) {
                Icon(Icons.Filled.AddAPhoto, null); Text("  Take today's photo")
            }
        }
    }
    delete?.let { d -> ConfirmDialog("Delete this photo?", "The photo of ${LocalDate.parse(d).format(dMon)} is gone for good.", "Delete", onDismiss = { delete = null }) { vm.deleteProgressPhoto(d); delete = null } }
}

/** A weigh-in to check or type: weight, and whatever else the scale showed. */
@Composable
fun ScaleDialog(vm: AppVm, form: ScaleForm) {
    fun t(x: Double?) = x?.let(::qtyText) ?: ""
    var kg by remember(form) { mutableStateOf(t(form.weightKg)) }
    val vals = remember(form) { mutableStateMapOf<String, String>().apply { Metrics.BODY.forEach { put(it.key, t(form.body[it.key])) } } }
    var all by remember(form) { mutableStateOf(false) }
    // typing by hand starts with the few that matter; a screenshot shows what it found
    val short = listOf("body_fat_pct", "muscle_kg", "visceral_fat", "waist_cm")
    val rows = Metrics.BODY.filter { all || it.key in short || it.key in form.body }
    AlertDialog(
        onDismissRequest = { vm.scale = null },
        title = { Text(if (form.fromPhoto) "Check the reading" else "Weigh-in") },
        text = {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("${if (form.day == vm.today()) "Today, " else ""}${form.day.format(DateTimeFormatter.ofPattern("EEE d MMM"))}. Only the weight is needed.")
                form.warning?.let { Text(it, color = Chilli, style = MaterialTheme.typography.bodyMedium) }
                NumberField("Weight, kg", kg, "scale-weight") { kg = it }
                rows.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { m -> NumberField(m.label + if (m.unit.isEmpty()) "" else ", ${m.unit}", vals[m.key] ?: "", "scale-${m.key}", Modifier.weight(1f)) { vals[m.key] = it } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (!all) TextButton(onClick = { all = true }) { Text("More numbers") }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val w = kg.toDoubleOrNull()
                    if (!Metrics.WEIGHT.ok(w)) { vm.message = "Type your weight in kg, like 84.6."; return@TextButton }
                    vm.saveScale(form.day, w!!, vals.mapNotNull { (k, v) -> v.toDoubleOrNull()?.let { k to it } }.toMap())
                },
                modifier = Modifier.testTag("scale-save"),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { vm.scale = null }) { Text("Cancel") } },
    )
}

/** A picture came in from another app: what is it? */
@Composable
fun SharedDialog(vm: AppVm, file: File) {
    fun done(go: () -> Unit) { vm.shared = null; go() }
    AlertDialog(
        onDismissRequest = { done { file.delete() } },
        title = { Text("What is in this picture?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { done { vm.cancelDraft(); vm.tab = com.microfoods.app.Tab.BODY; vm.scanScale(file) } },
                    colors = ButtonDefaults.buttonColors(containerColor = Leaf), modifier = Modifier.fillMaxWidth().testTag("shared-scale"),
                ) { Text("My scale result") }
                OutlinedButton(onClick = { done { vm.day = vm.today(); vm.startMeal(); vm.setPhoto(file) } }, modifier = Modifier.fillMaxWidth().testTag("shared-meal")) { Text("A meal") }
                OutlinedButton(onClick = { done { vm.cancelDraft(); vm.tab = com.microfoods.app.Tab.FOODS; vm.scanLabel(file) } }, modifier = Modifier.fillMaxWidth().testTag("shared-label")) { Text("A nutrition label") }
                Hint("Gemini reads the picture with your key, like your meal photos.")
            }
        },
        confirmButton = { TextButton(onClick = { done { file.delete() } }) { Text("Cancel") } },
    )
}
