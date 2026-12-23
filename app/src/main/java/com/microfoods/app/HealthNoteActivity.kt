package com.microfoods.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.microfoods.app.ui.Paper
import com.microfoods.app.ui.PlateTheme

/** Health Connect opens this from its permission screen: what the app does with the watch data. */
class HealthNoteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PlateTheme {
                Surface(color = Paper, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Your watch data in Micro Foods", style = MaterialTheme.typography.titleLarge)
                        Text("Micro Foods reads steps, sleep, workouts, resting heart rate, weight and body fat to show them next to your food and to mark gym days for you.")
                        Text("It never changes anything in Health Connect. The numbers stay on this phone, and go to your own Google Sheet only if you connected one.")
                        TextButton(onClick = { finish() }) { Text("Close") }
                    }
                }
            }
        }
    }
}
