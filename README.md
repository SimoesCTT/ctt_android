# CTT Recorder

An Android audio recorder that stores recordings in a custom `.ctt.npz` format.

Instead of writing raw PCM samples to disk, CTT Recorder applies a Short-Time
Fourier Transform at capture time and stores the complex spectral coefficients,
plus 24 complex-valued projections onto scaled Riemann zeros computed from the
raw signal.

Recordings can be reconstructed to standard WAV on demand. The `.ctt.npz`
file is numpy-compatible and can be read with `numpy.load()` on any machine
with Python.

## Features

- Record stereo audio at the device's native sample rate (typically 48 kHz)
- Encode to `.ctt.npz` on stop
- Reconstruct to WAV
- Import any audio the device can decode (MediaExtractor + MediaCodec)
- Load and play back existing `.ctt.npz` files
- Live waveform and 24-bar Riemann projection display
- No INTERNET permission
- No accounts, no ads, no tracking

## Format

Each `.ctt.npz` file contains:

- `real_ch0.npy`, `imag_ch0.npy`, `real_ch1.npy`, `imag_ch1.npy` —
  complex STFT coefficients, shape `[freqBins][nFrames]`, float32
- `freqs.npy`, `times.npy` — STFT axes
- `proj_energy_ch0.npy`, `proj_energy_ch1.npy` — per-zero energy, length 24
- `proj_binmag_ch0.npy`, `proj_binphase_ch0.npy` — per-zero STFT bin magnitude/phase
- `proj_timeenergy_ch0.npy` — per-zero time-domain projection energy
- `metadata.npy` — JSON metadata

## Building

Requires JDK 17+ and Android SDK 34.

    ./gradlew assembleDebug

APK lands at `app/build/outputs/apk/debug/app-debug.apk`.

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).

## Install

- **APK from Releases:** download the APK attached to a release on the
  [Releases page](../../releases) and open it on your Android device
  (allow installation from your browser/file manager when prompted).
  CI-built APKs are unsigned (release build) or debug-signed (fallback) —
  no signing key is stored in CI — so sign with your own key before
  redistributing if needed.
- **Build from source:** requires JDK 17 and the Android SDK; run
  `./gradlew assembleDebug` (or `gradle assembleDebug` if no wrapper is
  present) and install `app/build/outputs/apk/debug/app-debug.apk`.
