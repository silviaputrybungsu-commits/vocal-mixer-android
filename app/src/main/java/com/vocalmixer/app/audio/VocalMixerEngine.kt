package com.vocalmixer.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

data class VocalEffectSettings(
    val noiseGateDb: Float = -45f,
    val compressorThresholdDb: Float = -18f,
    val compressorRatio: Float = 3f,
    val lowGainDb: Float = 0f,
    val midGainDb: Float = 0f,
    val highGainDb: Float = 0f,
    val pitchSemitones: Float = 0f,
    val harmonyMix: Float = 0f,
    val echoMix: Float = 0f,
    val echoDelayMs: Float = 180f,
    val reverbMix: Float = 0f,
    val reverbDecay: Float = 0.45f,
    val outputGainDb: Float = 0f
)

enum class VocalPreset(val label: String) {
    NATURAL("Natural"),
    STUDIO("Studio"),
    RADIO("Radio"),
    WARM("Warm"),
    BRIGHT("Bright"),
    LIVE("Live")
}

fun VocalPreset.settings(): VocalEffectSettings = when (this) {
    VocalPreset.NATURAL -> VocalEffectSettings()
    VocalPreset.STUDIO -> VocalEffectSettings(
        noiseGateDb = -55f,
        compressorThresholdDb = -20f,
        compressorRatio = 4f,
        reverbMix = 0.18f,
        reverbDecay = 0.55f
    )
    VocalPreset.RADIO -> VocalEffectSettings(
        noiseGateDb = -42f,
        compressorThresholdDb = -12f,
        compressorRatio = 6f,
        lowGainDb = -2f,
        midGainDb = 3f,
        highGainDb = 4f,
        reverbMix = 0.08f
    )
    VocalPreset.WARM -> VocalEffectSettings(
        lowGainDb = 2f,
        midGainDb = 1f,
        highGainDb = -2f,
        compressorThresholdDb = -16f,
        echoMix = 0.12f,
        echoDelayMs = 220f,
        reverbMix = 0.22f
    )
    VocalPreset.BRIGHT -> VocalEffectSettings(
        highGainDb = 5f,
        midGainDb = 1f,
        pitchSemitones = 1f,
        harmonyMix = 0.14f,
        reverbMix = 0.16f
    )
    VocalPreset.LIVE -> VocalEffectSettings(
        noiseGateDb = -38f,
        compressorThresholdDb = -14f,
        compressorRatio = 5f,
        midGainDb = 2f,
        highGainDb = 2f,
        echoMix = 0.16f,
        echoDelayMs = 260f,
        reverbMix = 0.28f,
        reverbDecay = 0.58f
    )
}

class VocalMixerEngine {
    companion object {
        private const val SAMPLE_RATE = 48_000
        private const val CHANNEL_COUNT = 1
    }

    private val _inputLevel = MutableStateFlow(0f)
    val inputLevel: StateFlow<Float> = _inputLevel.asStateFlow()

    @Volatile
    private var running = false
    @Volatile
    private var settings = VocalEffectSettings()
    private var engineThread: Thread? = null

    fun updateSettings(settings: VocalEffectSettings) {
        this.settings = settings
    }

    fun start(context: Context) {
        if (running) return
        running = true
        engineThread = Thread({ processAudio(context) }, "VocalMixerAudio").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() {
        running = false
        engineThread?.join(1_000)
        engineThread = null
        _inputLevel.value = 0f
    }

    private fun processAudio(context: Context) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val usbInput = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { device ->
            device.isSource &&
                (device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET)
        }
        val usbOutput = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { device ->
            device.isSink &&
                (device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    device.type == AudioDeviceInfo.TYPE_USB_HEADSET)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        }

        val minRecord = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2_048)
        val recordBuilder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minRecord * 2)
        val record = recordBuilder.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && usbInput != null) {
            record.preferredDevice = usbInput
        }
        val minTrack = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2_048)
        val trackBuilder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minTrack * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
        val track = trackBuilder.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && usbOutput != null) {
            track.preferredDevice = usbOutput
        }

        if (record.state != AudioRecord.STATE_INITIALIZED ||
            track.state != AudioTrack.STATE_INITIALIZED
        ) {
            record.release()
            track.release()
            running = false
            return
        }

        val frameCount = 240
        val input = ShortArray(frameCount)
        val output = ShortArray(frameCount)
        val echoRing = FloatArray(SAMPLE_RATE)
        var echoPosition = 0
        val reverbRing = FloatArray(SAMPLE_RATE)
        var reverbPosition = 0
        var lowState = 0f
        var midState = 0f
        var compressorEnvelope = 0f
        var levelSmooth = 0f
        var pitchReadPosition = 0f
        val pitchRing = FloatArray(SAMPLE_RATE)
        var pitchWritePosition = 0

        record.startRecording()
        track.play()

        try {
            while (running) {
                val readCount = record.read(input, 0, frameCount, AudioRecord.READ_BLOCKING)
                if (readCount <= 0) continue
                val current = settings
                val echoDelaySamples = (current.echoDelayMs * SAMPLE_RATE / 1000f).toInt()
                    .coerceIn(1, echoRing.size - 1)
                val pitchRatio = 2f.pow(current.pitchSemitones / 12f)
                val gateThreshold = dbToLinear(current.noiseGateDb)
                val compressorThreshold = dbToLinear(current.compressorThresholdDb)
                val outputGain = dbToLinear(current.outputGainDb)

                var rmsSum = 0f
                for (i in 0 until readCount) {
                    var dry = input[i] / 32768f
                    rmsSum += dry * dry

                    if (abs(dry) < gateThreshold) dry *= 0.08f

                    val envelope = abs(dry)
                    val attack = 0.08f
                    compressorEnvelope = if (envelope > compressorEnvelope) {
                        attack * envelope + (1f - attack) * compressorEnvelope
                    } else {
                        0.02f * envelope + 0.98f * compressorEnvelope
                    }

                    if (compressorEnvelope > compressorThreshold) {
                        val excessDb = linearToDb(compressorEnvelope / compressorThreshold)
                        val compressedDb = excessDb / current.compressorRatio
                        dry *= compressorThreshold * dbToLinear(compressedDb) / compressorEnvelope
                    }

                    lowState += 0.025f * (dry - lowState)
                    midState += 0.006f * (dry - midState)
                    val lowBand = lowState
                    val midBand = dry - midState
                    val highBand = dry - lowState
                    dry = dry +
                        lowBand * dbToLinear(current.lowGainDb) +
                        midBand * dbToLinear(current.midGainDb) +
                        highBand * dbToLinear(current.highGainDb)

                    pitchRing[pitchWritePosition] = dry
                    pitchReadPosition += pitchRatio
                    if (pitchReadPosition >= SAMPLE_RATE) pitchReadPosition -= SAMPLE_RATE
                    val pitchOffset = pitchReadPosition.toInt().coerceIn(0, SAMPLE_RATE - 1)
                    val pitched = pitchRing[pitchOffset]
                    pitchWritePosition = (pitchWritePosition + 1) % SAMPLE_RATE
                    if (current.pitchSemitones != 0f || current.harmonyMix > 0f) {
                        dry = dry * (1f - current.harmonyMix) + pitched * current.harmonyMix
                    }

                    val echoRead = (echoPosition - echoDelaySamples).let {
                        if (it < 0) it + echoRing.size else it
                    }
                    val echoed = echoRing[echoRead]
                    echoRing[echoPosition] = (dry + echoed * 0.32f)
                        .coerceIn(-1f, 1f)
                    echoPosition = (echoPosition + 1) % echoRing.size
                    dry += echoed * current.echoMix

                    val reverbRead = (reverbPosition - (SAMPLE_RATE / 43)).let {
                        if (it < 0) it + reverbRing.size else it
                    }
                    val reverbSample = reverbRing[reverbRead]
                    reverbRing[reverbPosition] =
                        (dry + reverbSample * current.reverbDecay).coerceIn(-1f, 1f)
                    reverbPosition = (reverbPosition + 1) % reverbRing.size
                    dry += reverbSample * current.reverbMix

                    val processed = (dry * outputGain).coerceIn(-1f, 1f)
                    output[i] = (processed * 32767f).toInt().toShort()
                }

                val rms = sqrt(rmsSum / readCount)
                val levelDb = if (rms > 0.0001f) linearToDb(rms) else -60f
                val normalized = ((levelDb + 60f) / 60f).coerceIn(0f, 1f)
                levelSmooth = levelSmooth * 0.82f + normalized * 0.18f
                _inputLevel.value = levelSmooth
                track.write(output, 0, readCount, AudioTrack.WRITE_BLOCKING)
            }
        } finally {
            track.stop()
            track.release()
            record.stop()
            record.release()
        }
    }

    private fun dbToLinear(db: Float): Float =
        10f.pow(db / 20f)

    private fun linearToDb(linear: Float): Float =
        if (linear > 0f) 20f * kotlin.math.log10(linear) else -60f
}
