<p align="center">
  <img src="assets/logo.png" alt="Afinador logo" width="160"/>
</p>

<h1 align="center">Afinador</h1>

<p align="center">
  A fast, private chromatic guitar tuner for Android — classical &amp; electric.
</p>

<p align="center">
  <a href="https://github.com/manalejandro/Afinador/actions/workflows/ci.yml"><img src="https://github.com/manalejandro/Afinador/actions/workflows/ci.yml/badge.svg" alt="CI"/></a>
  <a href="https://github.com/manalejandro/Afinador/releases/latest"><img src="https://img.shields.io/github/v/release/manalejandro/Afinador" alt="Latest release"/></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue.svg" alt="MIT License"/></a>
  <img src="https://img.shields.io/badge/platform-Android%207.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 7.0+"/>
</p>

---

Afinador listens through your phone's microphone and tells you exactly how far
each string is from its target pitch — in cents — with a smooth analog-style
needle. It works with **classical (nylon)** and **electric** guitars, needs no
cable or adapter, and processes everything **on-device**: audio is never
recorded, stored, or uploaded.

## Features

- 🎯 **Accurate pitch detection** — YIN with anti-rumble filtering, 4096-sample
  frames (≈93 ms), multi-cycle refinement and sub-cent resolution. Weak
  fundamentals are rescued spectrally, so the high E can't be reported as the
  A string below it. After each pluck the lock-on waits out the briefly-sharp
  attack, then the needle is smoothed (median + EMA) so it settles in the green
  zone instead of flickering at its edge.
- 🔬 **Subharmonic protection** — when a reading is an exact 2×/3×/4× fraction
  of a string target and the spectrum supports the target, the pitch is scaled
  back up (body resonances and phone-mic roll-off otherwise pull low notes
  down). Pluck transients are skipped.
- 🎸 **Six tunings** — Standard, Drop D, Half Step Down, Open G, Open D and
  DADGAD.
- 🔄 **Auto & Manual modes** — Auto recognises which string you plucked
  (octave-folded when a pickup/mic emphasises a harmonic) and shows that
  string's target, like a hardware tuner. Manual locks onto one string; if you
  play a different one, the app tells you.
- 🔊 **Reference tones** — tap any string button (or the play button) to hear a
  synthesized plucked-string tone for tuning by ear.
- 🎚️ **A4 calibration** — adjustable reference pitch from 430 to 450 Hz,
  always visible in the header (amber when it isn't 440).
- 📊 **Cents gauge** — ±50 cents needle with a green "in tune" zone (±8 cents,
  with hysteresis to ±12 so it doesn't flicker) and clear *too low / too high*
  guidance.
- 🎛️ **Fine calibration** — ±10 cent offset in settings, to align every reading
  with another tuner or a reference instrument if you notice a constant
  difference.
- 🌗 **Warm amber & walnut theme** — light and dark, edge-to-edge, no ads, no
  tracking, no network permission.
- 💾 Remembers your tuning, mode and calibration between sessions.
- 🔆 Screen stays awake while the app is in use (no mid-string lock).

## Screenshots

<p align="center">
  <img src="assets/screenshots/light.png" alt="Light theme" width="260"/>
  <img src="assets/screenshots/dark.png" alt="Dark theme" width="260"/>
  <img src="assets/screenshots/settings.png" alt="A4 calibration" width="260"/>
</p>

## Install

Grab the latest `Afinador-vX.Y.Z.apk` from the
[Releases page](https://github.com/manalejandro/Afinador/releases/latest) and
sideload it (Android 7.0 / API 24 or newer).

> Release APKs are signed with a debug key by default so they install
> immediately. Maintainers can plug a real keystore in via repository secrets
> (see [Releases](#releases)).

## Usage

1. Grant microphone access when prompted.
2. Pick a tuning (Standard by default) and hold the phone near the sound hole
   (classical) or the amp/speaker (electric).
3. Pluck a string. The gauge shows the deviation in cents:
   - needle left of center → **too low**, tighten the string;
   - needle right of center → **too high**, loosen the string;
   - green needle & note → **in tune** (within ±8 cents).
4. Tap a string button to target it manually and hear its reference tone.

### Supported tunings

| Tuning         | 6    | 5    | 4    | 3    | 2    | 1    |
|----------------|------|------|------|------|------|------|
| Standard       | E2   | A2   | D3   | G3   | B3   | E4   |
| Drop D         | D2   | A2   | D3   | G3   | B3   | E4   |
| Half Step Down | D#2  | G#2  | C#3  | F#3  | A#3  | D#4  |
| Open G         | D2   | G2   | D3   | G3   | B3   | D4   |
| Open D         | D2   | A2   | D3   | F#3  | A3   | D4   |
| DADGAD         | D2   | A2   | D3   | G3   | A3   | D4   |

## How it works

```
Microphone (44.1 kHz mono, float or 16-bit; unprocessed source when available)
        │  AudioRecord (rate/source/encoding probed for device compatibility)
        ▼
  streaming 60 Hz high-pass (no per-frame transients)
        │
        ▼
  RMS gate + attack skip ──► YIN (frame = 4096, search 70 Hz – 1.5 kHz)
        │                    + harmonic-support check at τ, τ/2, τ/3
        │                    + target rescue (2×/3×/4× subharmonics)
        ▼
  attack-settle lock-on + median/EMA ──► string matcher / hysteresis ──► cents
        │
        ▼
  Compose UI (needle gauge)
```

- **Pitch detection**: the [YIN algorithm](https://asa.scitation.org/doi/10.1121/1.1458024)
  (de Cheveigné & Kawahara, 2002) — cumulative mean normalized difference of
  the autocorrelation-like difference function, absolute-threshold dip search,
  and parabolic interpolation for sub-sample precision. Frames are 4096
  samples (~93 ms at 44.1 kHz), enough periods of the low E2 for a stable
  estimate, and the difference function is only evaluated up to the longest
  guitar period, keeping it at ~4 ms per frame. Real strings are slightly
  inharmonic, so the estimate is refined over 2-6 cycles (later difference
  minima divided by their cycle count) before it reaches the UI. Implemented
  in pure Kotlin (`audio/PitchDetector.kt`) and covered by JVM unit tests with
  nylon/steel plucked-string signals, Karplus-Strong strings cross-checked
  against an independent autocorrelation reference, body-resonance mixes,
  background noise, mains hum and detuned strings.
- **Subharmonic rescue**: a weak fundamental or the guitar's ~110 Hz body
  resonance can make the detector lock one octave or a twelfth below the
  played note (E4 reads as A2). Harmonic-support scoring plus the active
  tuning's string frequencies (`detect(frame, targets)`) detect and rescale
  those readings, keeping the precision of the clean lower dip.
- **String matching**: `music/TuningMatcher.kt` maps the reading onto the
  nearest string, folding octave-high readings back onto the string that
  produced them, so auto mode always shows the string you are actually
  playing.
- **Stability**: after each pluck the tracker (`audio/PitchTracker.kt`) waits for
  the pitch to stop drifting before it locks, because the string is briefly sharp
  right after the attack (pick tension + bright inharmonic partials). Showing that
  transient would sit "close but not green" and invite you to tune a note that is
  about to drop on its own. Once settled, a median filter plus an EMA keep the
  needle from flickering at the edge of the green zone, a ±15 cent note hysteresis
  (`music/NoteStabilizer.kt`) stops the note name flickering between neighbouring
  semitones, and a jump of more than ~85 cents snaps the smoother so changing
  strings shows the new note immediately instead of gliding through wrong
  intermediate values.
- **Device compatibility**: the engine tries the `UNPROCESSED` audio source
  first (cleanest signal), then `MIC`, at 44.1/48/22.05 kHz, with float and
  16-bit PCM, until one combination initializes.
- **Reference tones**: additive synthesis (fundamental + 6 harmonics) with an
  exponential decay envelope, played through `AudioTrack`.
- **UI**: Jetpack Compose + Material 3, custom `Canvas` gauge.

## Building from source

Requirements: JDK 25 (the Gradle daemon toolchain provisions it automatically),
Android SDK with platform 37.

```bash
git clone https://github.com/manalejandro/Afinador.git
cd Afinador
./gradlew assembleDebug        # debug APK
./gradlew test                 # JVM unit tests (pitch detector, note math)
./gradlew assembleRelease      # release APK (see signing below)
```

The APK lands in `app/build/outputs/apk/`.

### Regenerating the logo

The launcher icons and `assets/logo.png` are rendered from the same design by
a small Pillow script:

```bash
python3 scripts/generate_logo.py
```

## Releases

Pushing a tag like `v1.2.0` triggers the
[Release workflow](.github/workflows/release.yml), which:

1. runs the unit tests,
2. builds a release APK stamped with the tag as `versionName`,
3. attaches `Afinador-v1.2.0.apk` to a GitHub Release with generated notes.

```bash
git tag v1.0.0
git push origin v1.0.0
```

**Signing:** by default the workflow signs with a generated debug key so the
APK is sideloadable out of the box. To sign with your own keystore, add these
repository secrets:

| Secret                   | Value                              |
|--------------------------|------------------------------------|
| `SIGNING_KEYSTORE_BASE64`| `base64 -w0 your.keystore`         |
| `SIGNING_STORE_PASSWORD` | keystore password                  |
| `SIGNING_KEY_ALIAS`      | key alias                          |
| `SIGNING_KEY_PASSWORD`   | key password                       |

## Project layout

```
app/src/main/java/com/manalejandro/afinador/
├── audio/          # TunerEngine (mic capture), PitchDetector (YIN), TonePlayer
├── music/          # NoteUtils (freq ⇄ MIDI  cents), Tuning presets
├── ui/             # TunerViewModel, TunerScreen, gauge component, theme
└── MainActivity.kt
app/src/test/       # JVM unit tests
assets/             # logo (PNG + SVG)
scripts/            # logo / launcher icon generator
.github/workflows/  # CI + tag-triggered release
```

## Privacy

Afinador requests **only** the microphone permission. Audio is analyzed in
memory in real time and discarded immediately; the app has no network
permission, no analytics, and no ads.

## License

[MIT](LICENSE) © 2026 manalejandro
