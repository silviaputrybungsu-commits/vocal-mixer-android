# Vocal Mixer

MVP Android native untuk pemrosesan vokal real-time. Aplikasi menyediakan:

- Reverb dan Echo
- Pitch shift dan deteksi level input
- Noise Gate
- Compressor
- Equalizer Low/Mid/High
- Preset vokal
- Monitor audio melalui headphone

## Build

```bash
./gradlew assembleDebug
```

## Pengembangan

Proyek menggunakan Kotlin, Jetpack Compose, AudioRecord, dan AudioTrack. Pemrosesan dijalankan pada thread audio terpisah dengan buffer PCM 16-bit pada 48 kHz.