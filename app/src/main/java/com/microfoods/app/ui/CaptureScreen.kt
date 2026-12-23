package com.microfoods.app.ui

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.microfoods.app.AppVm
import com.microfoods.app.Go
import com.microfoods.app.Photos
import com.microfoods.app.Scanner
import com.microfoods.core.AppData
import com.microfoods.core.Coach
import com.microfoods.core.Days
import java.io.File
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureScreen(vm: AppVm, data: AppData) {
    val d = vm.draft ?: return
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val host = rememberMessages(vm)
    var pending by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending
        if (ok && f != null && f.length() > 0) vm.setPhoto(f) else f?.delete()
        pending = null
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) runCatching { Photos.copyIn(ctx, uri) }.onSuccess(vm::setPhoto).onFailure { vm.message = "Could not read that photo." }
    }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(vm::spoken)
    }
    fun speak() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "What did you eat? Say \"3 chapati, 1 katori varan\"")
        runCatching { speech.launch(i) }.onFailure { vm.message = "No voice typing on this phone. Use the microphone on your keyboard instead." }
    }
    fun scan() = Scanner.scan(ctx, vm::barcode) { vm.message = it }
    // opened from the widget, a reminder or the icon's menu
    LaunchedEffect(vm.askFor) {
        val a = vm.askFor ?: return@LaunchedEffect
        vm.askFor = null
        if (a == Go.SPEAK) speak() else scan()
    }
    val thumb = remember(d.photoFile) { Photos.thumb(d.photoFile, 900)?.asImageBitmap() }
    val hasKey = data.settings.hasGeminiKey

    Scaffold(
        containerColor = Paper,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("New meal")
                        d.forDay?.let { Hint("for ${it.format(DateTimeFormatter.ofPattern("EEE d MMM"))}") }
                    }
                },
                navigationIcon = { IconButton(onClick = vm::cancelDraft) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper),
            )
        },
        snackbarHost = { SnackbarHost(host, Modifier.imePadding()) },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(if (thumb != null) 240.dp else 150.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { val f = Photos.newFile(ctx); pending = f; camera.launch(Photos.uriFor(ctx, f)) },
                contentAlignment = Alignment.Center,
            ) {
                if (thumb != null) Image(thumb, "Meal photo", Modifier.fillMaxSize().testTag("photo"), contentScale = ContentScale.Crop)
                else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.CameraAlt, null, tint = Quiet)
                    Text("Tap to take a photo of the plate", color = Quiet)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { val f = Photos.newFile(ctx); pending = f; camera.launch(Photos.uriFor(ctx, f)) },
                    modifier = Modifier.weight(1f).testTag("camera"), colors = ButtonDefaults.buttonColors(containerColor = Leaf),
                ) { Icon(Icons.Filled.CameraAlt, null); Text(if (thumb == null) "  Camera" else "  Retake") }
                OutlinedButton(
                    onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.weight(1f).testTag("gallery"),
                ) { Icon(Icons.Filled.PhotoLibrary, null); Text("  Gallery") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { focus.clearFocus(); speak() }, modifier = Modifier.weight(1f).testTag("speak")) { Icon(Icons.Filled.Mic, null); Text("  Speak") }
                OutlinedButton(onClick = { focus.clearFocus(); scan() }, modifier = Modifier.weight(1f).testTag("scan")) { Icon(Icons.Filled.QrCodeScanner, null); Text("  Barcode") }
            }
            OutlinedTextField(
                value = d.hint, onValueChange = vm::setHint, modifier = Modifier.fillMaxWidth().testTag("hint"),
                label = { Text(if (thumb == null) "Or type what you ate" else "Hint (optional)") },
                placeholder = { Text("ghee roti, 3 chapati, 1 katori varan, home-cooked") },
                minLines = 2,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Days.SLOTS) { s -> FilterChip(selected = d.slot == s, onClick = { vm.setSlot(s) }, label = { Text(s) }, modifier = Modifier.testTag("slot-$s")) }
            }
            Button(
                onClick = { focus.clearFocus(); vm.analyse() }, enabled = d.photoFile != null || d.hint.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("analyse"),
                colors = ButtonDefaults.buttonColors(containerColor = Leaf),
            ) { Text(if (d.photoFile == null) "Read my description" else "Identify the food") }
            if (!hasKey) Hint("Reading photos needs your free Gemini key (Settings). Plain text like \"3 chapati, 1 katori varan\" and the options below work without it.", Amber)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { focus.clearFocus(); vm.startQuickAdd() }, modifier = Modifier.weight(1f).testTag("quick")) {
                    Icon(Icons.Filled.Bolt, null); Text(" Quick add kcal")
                }
                OutlinedButton(onClick = { focus.clearFocus(); vm.manualEntry() }, modifier = Modifier.weight(1f).testTag("manual")) {
                    Icon(Icons.Filled.EditNote, null); Text(" Pick foods")
                }
            }

            if (data.favourites.isNotEmpty()) {
                Section("Favourites: one tap to log")
                data.favourites.forEach { f ->
                    val kcal = f.items.sumOf { (it.nutrients(vm.db, data.settings.portions)?.kcal) ?: 0.0 }
                    val protein = f.items.sumOf { (it.nutrients(vm.db, data.settings.portions)?.protein) ?: 0.0 }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBg),
                        modifier = Modifier.fillMaxWidth().clickable { vm.logFavourite(f) }.testTag("fav-${f.name}"),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Star, null, tint = Turmeric)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, fontWeight = FontWeight.Medium)
                                Hint(f.items.joinToString(", ") { it.seenAs }, Quiet)
                            }
                            Text("${fmt0(kcal)} kcal\n${fmt0(protein)} g P", style = MaterialTheme.typography.bodySmall, color = Quiet)
                        }
                    }
                }
            }
            val recent = remember(data.meals, d.slot) { Coach.usual(data.meals, d.slot) }
            if (recent.isNotEmpty()) {
                Section("Your usual ${d.slot.lowercase()} and recent meals")
                recent.forEach { m ->
                    Column(Modifier.fillMaxWidth().clickable { vm.logAgain(m) }.padding(vertical = 8.dp)) {
                        Row {
                            Text("${m.slot} · ${fmt0(m.total.kcal)} kcal · ${fmt0(m.total.protein)} g P", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text("Log again", color = Leaf, style = MaterialTheme.typography.labelLarge)
                        }
                        Hint(m.summary())
                    }
                    HorizontalDivider()
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
