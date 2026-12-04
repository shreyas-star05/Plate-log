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
import com.microfoods.core.RangeStats
import com.microfoods.core.Stats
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
    var weightOpen by remember { mutableStateOf(false) }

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
                DayBars("Protein g per day", st.days.map { it.n.protein }, s.proteinTarget, st.days.map { it.day.format(weekday).take(2) }, Color(0xFF3D6FA8), "chart-protein")
            }
            if (shown.loggedDays > 0) item { DetailsCard(shown) }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Weight", fontWeight = FontWeight.SemiBold)
                        val readings = st.days.filter { it.weightKg != null }
                        if (readings.isEmpty()) Hint("No weight this week. Step on the scale and add it: once a month is enough to see the trend.")
                        readings.forEach { d -> Text("${d.day.format(shortDay)}: ${fmt1(d.weightKg)} kg") }
                        val before = data.weightOnOrBefore(from.minusDays(1).toString())
                        val last = readings.lastOrNull()?.weightKg
                        if (before != null && last != null) {
                            val ch = last - before.second
                            Hint("${if (ch >= 0) "+" else ""}${fmt1(ch)} kg since ${java.time.LocalDate.parse(before.first).format(shortDay)} (${fmt1(before.second)} kg)")
                        }
                        TextButton(onClick = { weightOpen = true }, modifier = Modifier.testTag("week-weight")) { Text("Add today's weight") }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEEF4F0))) {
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
    if (weightOpen) {
        TextDialog("Weight today", "kg (Dr Trust scale)", data.dayNote(today.toString())?.weightKg?.let { fmt1(it) } ?: "", number = true, tag = "weight", onDismiss = { weightOpen = false }) { v ->
            weightOpen = false
            val kg = v.toDoubleOrNull()
            if (kg == null || kg < 30 || kg > 250) vm.message = "Type your weight in kg, like 84.6." else vm.setWeight(today, kg)
        }
    }
}

@Composable
private fun SummaryCard(st: RangeStats, kcalTarget: Double, proteinTarget: Double) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.testTag("week-summary")) {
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
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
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
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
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

