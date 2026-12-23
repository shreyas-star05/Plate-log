package com.microfoods.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.microfoods.app.AppVm
import com.microfoods.core.AppData
import com.microfoods.core.Coach
import com.microfoods.core.RangeStats
import com.microfoods.core.Stats
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val shortDay = DateTimeFormatter.ofPattern("d MMM")
private val weekday = DateTimeFormatter.ofPattern("EEE")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekScreen(vm: AppVm, data: AppData) {
    val host = rememberMessages(vm)
    val ctx = LocalContext.current
    val s = data.settings
    val today = vm.today()
    val from = vm.weekStart
    val to = minOf(from.plusDays(6), today)
    val st = remember(data, from, to) { Stats.range(data, from, from.plusDays(6)) }
    val shown = remember(data, from, to) { Stats.range(data, from, to) }

    Scaffold(
        containerColor = Paper,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.goWeek(-1) }, modifier = Modifier.testTag("week-prev")) { Icon(Icons.Filled.ChevronLeft, "Previous week") }
                        Text("${from.format(shortDay)} to ${from.plusDays(6).format(shortDay)}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { vm.goWeek(1) }, enabled = from.plusWeeks(1) <= today, modifier = Modifier.testTag("week-next")) { Icon(Icons.Filled.ChevronRight, "Next week") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper),
            )
        },
        bottomBar = { BottomTabs(vm) },
        snackbarHost = { SnackbarHost(host, Modifier.imePadding()) },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).testTag("week-list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SummaryCard(shown, s.kcalTarget, s.proteinTarget) }
            item {
                DayBars("kcal per day", st.days.map { it.n.kcal }, s.kcalTarget, st.days.map { it.day.format(weekday).take(2) }, Leaf, "chart-kcal")
            }
            item {
                DayBars("Protein g per day", st.days.map { it.n.protein }, s.proteinTarget, st.days.map { it.day.format(weekday).take(2) }, Blue, "chart-protein")
            }
            if (shown.loggedDays > 0) item { DetailsCard(shown) }
            item { MicroCard(vm, data, from, to) }
            item { HabitsCard(data, from, to) }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = TintLeaf)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Ask Claude about this week", fontWeight = FontWeight.SemiBold)
                        Hint("Sends your targets, these days' foods and a list of exact questions. Pick Claude in the share list, or copy and paste it into a chat.")
                        Button(
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Micro Foods: $from to $to")
                                    putExtra(Intent.EXTRA_TEXT, vm.claudeText(from, to))
                                }
                                ctx.startActivity(Intent.createChooser(send, "Send to Claude"))
                            },
                            enabled = shown.loggedDays > 0, colors = ButtonDefaults.buttonColors(containerColor = Leaf), modifier = Modifier.fillMaxWidth().testTag("send-claude"),
                        ) { Icon(Icons.AutoMirrored.Filled.Send, null); Text("  Send to Claude") }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Micro Foods", vm.claudeText(from, to)))
                                    vm.message = "Copied. Paste it into a Claude chat."
                                },
                                enabled = shown.loggedDays > 0, modifier = Modifier.weight(1f).testTag("copy-claude"),
                            ) { Icon(Icons.Filled.ContentCopy, null); Text(" Copy") }
                            OutlinedButton(
                                onClick = {
                                    val f = vm.csvFile(from, to)
                                    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".photos", f)
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/csv"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    ctx.startActivity(Intent.createChooser(send, "Share the CSV"))
                                },
                                enabled = shown.loggedDays > 0, modifier = Modifier.weight(1f).testTag("csv"),
                            ) { Icon(Icons.Filled.TableChart, null); Text(" CSV file") }
                        }
                    }
                }
            }
        }
    }
}

/** Vitamins and minerals from the foods logged, against the Indian daily allowances. */
@Composable
private fun MicroCard(vm: AppVm, data: AppData, from: LocalDate, to: LocalDate) {
    val r = remember(data.meals, from, to) { Coach.micros(data, vm.db, from, to) } ?: return
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.testTag("micros")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Vitamins and minerals", fontWeight = FontWeight.SemiBold)
            Hint("Average per logged day, against ICMR-NIN 2020 allowances for a man.")
            r.lines.forEach { l -> MacroBar(l.m.label, l.avg, l.m.target, l.m.unit) }
            if (r.coverage < 0.95) Hint("Known for ${Math.round(r.coverage * 100)}% of your kcal: AI estimates, quick adds and packaged foods carry no vitamin data, so the real numbers are higher.", Amber)
            val low = r.lines.filter { it.share < 0.7 }.sortedBy { it.share }.take(3)
            if (low.isNotEmpty() && r.coverage >= 0.5) {
                Text("Good sources of what is low", fontWeight = FontWeight.SemiBold)
                low.forEach { l ->
                    Text(
                        "${l.m.label}: " + Coach.sources(l.m.key, data, vm.db).joinToString(", ") { (p, v) -> "${p.text()} (${Math.round(100 * v / l.m.target)}%)" },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** Water, steps, sleep and weight in one line each, only where there is something to show. */
@Composable
private fun HabitsCard(data: AppData, from: LocalDate, to: LocalDate) {
    val days = data.days.filter { it.day >= from.toString() && it.day <= to.toString() }
    fun avg(xs: List<Double>) = if (xs.isEmpty()) null else xs.average()
    val water = avg(days.filter { it.waterMl > 0 }.map { it.waterMl / 1000.0 })
    val steps = avg(days.mapNotNull { it.watch["steps"] })
    val sleep = avg(days.mapNotNull { it.watch["sleep_min"] })
    val kg = days.filter { it.weightKg != null }.sortedBy { it.day }
    val lines = listOfNotNull(
        water?.let { "Water" to "${fmt1(it)} L a day" }, steps?.let { "Steps" to "${fmt0(it)} a day" },
        sleep?.let { "Sleep" to "${(it / 60).toInt()} h ${(it % 60).toInt()} min a night" },
        days.count { it.dayType == "Gym" }.takeIf { it > 0 }?.let { "Gym" to "$it of ${data.settings.gymTarget} days" },
        kg.lastOrNull()?.let { "Weight" to "${fmt1(it.weightKg)} kg" + if (kg.size > 1) " (${"%+.1f".format(it.weightKg!! - kg.first().weightKg!!)})" else "" },
    )
    if (lines.isEmpty()) return
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth().testTag("habits")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            lines.forEach { (a, b) -> Row { Text(a, Modifier.weight(1f)); Text(b, color = Quiet) } }
        }
    }
}

@Composable
private fun SummaryCard(st: RangeStats, kcalTarget: Double, proteinTarget: Double) {
    Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.testTag("week-summary")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${st.loggedDays} of ${st.days.size} days logged", fontWeight = FontWeight.SemiBold)
            val avg = st.avg
            if (avg == null) {
                Hint("Nothing logged in these days yet.")
            } else {
                TargetBar("avg kcal", avg.kcal, kcalTarget, "")
                TargetBar("avg prot.", avg.protein, proteinTarget, "g")
                Text("kcal within 10% of target on ${st.kcalOnTarget} day(s); protein at 90% or more on ${st.proteinOnTarget} day(s).", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun DetailsCard(st: RangeStats) {
    Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (st.gymAvgKcal != null || st.restAvgKcal != null) {
                Text("Gym vs rest days", fontWeight = FontWeight.SemiBold)
                Text("Gym: ${fmt0(st.gymAvgKcal)} kcal, ${fmt0(st.gymAvgProtein)} g protein (avg)")
                Text("Rest: ${fmt0(st.restAvgKcal)} kcal, ${fmt0(st.restAvgProtein)} g protein (avg)")
                Spacer(Modifier.height(4.dp))
            }
            if (st.proteinBySlot.isNotEmpty()) {
                Text("Protein by meal (per logged day)", fontWeight = FontWeight.SemiBold)
                Text(st.proteinBySlot.entries.sortedByDescending { it.value }.joinToString("   ") { "${it.key} ${fmt0(it.value)} g" })
                Spacer(Modifier.height(4.dp))
            }
            Text("Most kcal from", fontWeight = FontWeight.SemiBold)
            st.topKcal.forEach { (name, v) -> Row { Text(name, Modifier.weight(1f)); Text("${fmt0(v)} kcal", color = Quiet) } }
            Spacer(Modifier.height(4.dp))
            Text("Most protein from", fontWeight = FontWeight.SemiBold)
            st.topProtein.forEach { (name, v) -> Row { Text(name, Modifier.weight(1f)); Text("${fmt0(v)} g", color = Quiet) } }
        }
    }
}

/** Seven bars with a dashed target line. Days with nothing logged have no bar. */
@Composable
private fun DayBars(title: String, values: List<Double>, target: Double, labels: List<String>, color: Color, tag: String) {
    Card(colors = CardDefaults.cardColors(containerColor = CardBg)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Hint("dashed line: target ${fmt0(target)}")
            }
            Spacer(Modifier.height(8.dp))
            val maxV = maxOf(target * 1.25, values.maxOrNull() ?: 0.0, 1.0)
            Canvas(Modifier.fillMaxWidth().height(130.dp).testTag(tag)) {
                val slot = size.width / values.size
                val barW = slot * 0.56f
                values.forEachIndexed { i, v ->
                    if (v <= 0) return@forEachIndexed
                    val h = (v / maxV * size.height).toFloat()
                    drawRoundRect(
                        color = if (v > target * 1.1) Chilli else color,
                        topLeft = Offset(i * slot + (slot - barW) / 2, size.height - h),
                        size = Size(barW, h), cornerRadius = CornerRadius(8f, 8f),
                    )
                }
                val ty = (size.height - target / maxV * size.height).toFloat()
                drawLine(Quiet, Offset(0f, ty), Offset(size.width, ty), strokeWidth = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
            }
            Row { values.forEach { v -> Text(if (v > 0) fmt0(v) else "", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall) } }
            Row { labels.forEach { l -> Text(l, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = Quiet) } }
        }
    }
}

