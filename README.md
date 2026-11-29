# Boost EQ

A 15-band equalizer with a loudness boost for Android 15 (min Android 10).

- **In-app player:** open audio files or a whole folder; playback runs through a
  custom DSP chain (15 RBJ peaking biquads, preamp boost 0…+15 dB, tanh soft
  limiter) via a Media3 `AudioProcessor`, so every band genuinely works.
- **System-wide mode:** a foreground service attaches `Equalizer`,
  `LoudnessEnhancer` and `BassBoost` to the global audio session (0). The 15 UI
  bands are mapped onto however many bands the device EQ exposes. Some apps use
  their own audio session and ignore session 0 — on stock Android without root
  no app can force EQ onto those, so this is the closest working thing.
- **Presets:** Flat, Bass Boost, Treble Boost, Vocal, Rock, Pop, Dance, Jazz,
  Classical, plus your own saved presets (long-press a custom preset to delete).

Builds run on GitHub Actions and are signed with Delukz's release key so
updates install over earlier versions.
