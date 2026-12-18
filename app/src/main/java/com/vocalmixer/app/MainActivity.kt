package com.vocalmixer.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.compose.ui.platform.LocalContext
import com.vocalmixer.app.audio.VocalMixerEngine
import com.vocalmixer.app.audio.VocalPreset
import com.vocalmixer.app.audio.settings
import com.vocalmixer.app.overlay.LiveMixerOverlayService

class MainActivity : ComponentActivity() {
    private val mixerEngine = VocalMixerEngine()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VocalMixerTheme {
                VocalMixerScreen(
                    engine = mixerEngine,
                    hasPermission = ActivityCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                )
            }
        }
    }

    override fun onDestroy() {
        mixerEngine.stop()
        super.onDestroy()
    }
}

@Composable
fun VocalMixerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = androidx.compose.material3.darkColorScheme(
            primary = Color(0xFFA78BFA),
            secondary = Color(0xFF38BDF8),
            background = Color(0xFF09090B),
            surface = Color(0xFF18181B)
        ),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VocalMixerScreen(
    engine: VocalMixerEngine,
    hasPermission: Boolean
) {
    val context = LocalContext.current
    var permissionGranted by remember { mutableStateOf(hasPermission) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
    }

    var liveEnabled by remember { mutableStateOf(false) }
    var selectedPreset by remember { mutableStateOf(VocalPreset.STUDIO) }
    var settings by remember { mutableStateOf(selectedPreset.settings()) }
    val inputLevel by engine.inputLevel.collectAsState()
    var overlayEnabled by remember {
        mutableStateOf(Settings.canDrawOverlays(context))
    }
    val overlayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        overlayEnabled = Settings.canDrawOverlays(context)
        if (overlayEnabled) {
            context.startForegroundService(
                Intent(context, LiveMixerOverlayService::class.java)
            )
        }
    }

    fun applyPreset(preset: VocalPreset) {
        selectedPreset = preset
        settings = preset.settings()
        engine.updateSettings(settings)
    }

    Column(
        modifier = Modifier
            .fillMaxSize
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            title = {
                Text(
                    "Vocal Mixer",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            }
        )

        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                if (liveEnabled) "LIVE PROCESSING" else "READY",
                                fontWeight = FontWeight.Bold,
                                color = if (liveEnabled) Color(0xFFF87171)
                                else MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "48 kHz • Mono • Low latency",
                                color = Color(0xFFA1A1AA),
                                fontSize = 13.sp
                            )
                        }
                        Switch(
                            checked = liveEnabled,
                            onCheckedChange = { enabled ->
                                if (!permissionGranted) {
                                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else if (enabled) {
                                    engine.updateSettings(settings)
                                    engine.start(this@MainActivity)
                                    liveEnabled = true
                                } else {
                                    engine.stop()
                                    liveEnabled = false
                                }
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                                    Text(
                                        "Floating control",
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        if (overlayEnabled) "Aktif di atas aplikasi lain"
                                        else "Butuh izin overlay",
                                        color = Color(0xFFA1A1AA),
                                        fontSize = 13.sp
                                    )
                        }
                        Button(
                                    onClick = {
                                        if (overlayEnabled) {
                                            context.stopService(
                                                Intent(context, LiveMixerOverlayService::class.java)
                                            )
                                            overlayEnabled = false
                                        } else {
                                            overlayLauncher.launch(
                                                Intent(
                                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:${context.packageName}")
                                                )
                                            )
                                        }
                                    }
                        ) {
                                    Text(if (overlayEnabled) "Matikan" else "Aktifkan")
                        }
                    }
                    Text("INPUT LEVEL", fontSize = 11.sp, color = Color(0xFFA1A1AA))
                    LinearProgressIndicator(
                        progress = { inputLevel },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(CircleShape),
                        color = if (inputLevel > 0.85f) Color(0xFFF87171)
                        else Color(0xFF34D399)
                    )
                }
            }

            Text("PRESET", fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VocalPreset.entries.take(3).forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset,
                        onClick = { applyPreset(preset) },
                        label = { Text(preset.label) }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VocalPreset.entries.drop(3).forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset,
                        onClick = { applyPreset(preset) },
                        label = { Text(preset.label) }
                    )
                }
            }

            EffectCard(title = "VOICE CLEANUP") {
                EffectSlider(
                    label = "Noise Gate",
                    value = settings.noiseGateDb,
                    range = -70f..-20f,
                    valueText = "${settings.noiseGateDb.toInt()} dB"
                ) {
                    settings = settings.copy(noiseGateDb = it)
                    engine.updateSettings(settings)
                }
                EffectSlider(
                    label = "Compressor",
                    value = settings.compressorRatio,
                    range = 1f..10f,
                    valueText = "${settings.compressorRatio.toInt()}:1"
                ) {
                    settings = settings.copy(compressorRatio = it)
                    engine.updateSettings(settings)
                }
            }

            EffectCard(title = "TONE") {
                EffectSlider(
                    label = "Low",
                    value = settings.lowGainDb,
                    range = -12f..12f,
                    valueText = "${settings.lowGainDb.toInt()} dB"
                ) {
                    settings = settings.copy(lowGainDb = it)
                    engine.updateSettings(settings)
                }
                EffectSlider(
                    label = "Mid",
                    value = settings.midGainDb,
                    range = -12f..12f,
                    valueText = "${settings.midGainDb.toInt()} dB"
                ) {
                    settings = settings.copy(midGainDb = it)
                    engine.updateSettings(settings)
                }
                EffectSlider(
                    label = "High",
                    value = settings.highGainDb,
                    range = -12f..12f,
                    valueText = "${settings.highGainDb.toInt()} dB"
                ) {
                    settings = settings.copy(highGainDb = it)
                    engine.updateSettings(settings)
                }
            }

            EffectCard(title = "PITCH + HARMONY") {
                EffectSlider(
                    label = "Pitch",
                    value = settings.pitchSemitones,
                    range = -12f..12f,
                    valueText = "${settings.pitchSemitones.toInt()} semi"
                ) {
                    settings = settings.copy(pitchSemitones = it)
                    engine.updateSettings(settings)
                }
                EffectSlider(
                    label = "Harmony",
                    value = settings.harmonyMix,
                    range = 0f..1f,
                    valueText = "${(settings.harmonyMix * 100).toInt()}%"
                ) {
                    settings = settings.copy(harmonyMix = it)
                    engine.updateSettings(settings)
                }
            }

            EffectCard(title = "SPACE") {
                EffectSlider(
                    label = "Echo",
                    value = settings.echoMix,
                    range = 0f..1f,
                    valueText = "${(settings.echoMix * 100).toInt()}%"
                ) {
                    settings = settings.copy(echoMix = it)
                    engine.updateSettings(settings)
                }
                EffectSlider(
                    label = "Reverb",
                    value = settings.reverbMix,
                    range = 0f..1f,
                    valueText = "${(settings.reverbMix * 100).toInt()}%"
                ) {
                    settings = settings.copy(reverbMix = it)
                    engine.updateSettings(settings)
                }
            }
        }
    }
}

@Composable
fun EffectCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            content()
        }
    }
}

@Composable
fun EffectSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, fontSize = 14.sp)
            AssistChip(
                onClick = {},
                label = { Text(valueText, fontSize = 12.sp) }
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}
