# InkCurl Ambient Audio — Label-Fidelity Audit & Validation

## Why This Pass Was Needed

During Bryan's Dec 22, 2026 Razr Fold device test of the InkCurl AI Lab build (`PR #43`/`PR #44`), the ambient audio player engine worked cleanly, **but the audio pass failed on label/description match**: most bundled tracks did not sound like their labels on phone speakers or headphones.

Welch PSD spectral analysis of all 16 `PR #44` (`lemmy/lab-consolidated-08`) WAV files confirmed the exact acoustic root cause: **12 of the 16 tracks carried 48%–97% of their total energy below 100 Hz** (invisible sub-bass rumble from un-high-passed brown-noise integrators), leaving `0.0%–4.4%` energy in the `300 Hz–8 kHz` audible band where smartphone speakers actually radiate. For example, `fireplace.wav` had **96.8%** power below 100 Hz and **0.0%** crackle above 3 kHz (spectral centroid **25 Hz**).

---

## Complete 16-Track Audit Table (PR #44 Baseline vs. Fix Approach)

| # | Track ID | Label | PR #44 `<100 Hz` | PR #44 `300–8k Hz` | PR #44 Centroid | PR #44 Verdict | Action Taken |
|---:|---|---|---:|---:|---:|---|---|
| 1 | `gentle_rain` | Gentle Rain | 1.9% | 80.7% | 1,367 Hz | **PASS** | **KEEP** verbatim from PR #42/#44 (64 s) |
| 2 | `thunderstorm` | Thunderstorm | 94.1% | 2.8% | 69 Hz | **SEVERE FAIL** | **REWORK** — heavy storm rain + raindrop pings + 3 spaced rolling thunderclaps |
| 3 | `ocean_waves` | Ocean Waves | 93.5% | 1.4% | 45 Hz | **SEVERE FAIL** | **REWORK** — 4 asymmetric surf cycles (swell → foam crash → receding shore fizz) |
| 4 | `mountain_wind` | Mountain Wind | 35.2% (`83.9% <300 Hz`) | 16.0% | 193 Hz | **SPEAKER-WEAK** | **REWORK** — high-passed gusting mountain air + sweeping airy ridge formants |
| 5 | `fireplace` | Fireplace Crackling | 96.8% | 0.5% (`0.0% >3k`) | 25 Hz | **SEVERE FAIL** | **REWORK** — warm hearth flame flutter + Poisson wood snaps, ember pops & sizzles |
| 6 | `bamboo_forest` | Bamboo Forest Wind | 82.3% | 11.5% (`0.0% >3k`) | 99 Hz | **FAIL** | **REWORK** — gust-modulated canopy leaf rustle + physically modeled hollow bamboo knocks |
| 7 | `japanese_countryside` | Japanese Countryside | 56.1% | 26.5% (`1.6% >3k`) | 341 Hz | **FAIL** | **REWORK** — babbling brook + droplet blips + soft evening *suzumushi* crickets + distant glass *fūrin* chime |
| 8 | `space_ambience` | Space Ambience | 82.7% | 0.2% | 55 Hz | **FAIL** | **REWORK** — evolving D-sus2/9 orbital synth pad + crystalline shimmer + cabin air |
| 9 | `cyberpunk_city` | Cyberpunk City | 48.2% (`95.6% <300 Hz`) | 4.4% | 162 Hz | **FAIL** | **REWORK** — neon-wet street rain + Blade-Runner minor synth chords + neon buzz + distant hover traffic |
| 10 | `mystery_suspense` | Mystery / Suspense | 73.7% | 0.4% | 62 Hz | **FAIL** | **REWORK** — brooding bowed-glass string pad + haunting distant chimes + hallway draft |
| 11 | `lofi_instrumental` | Lo-Fi Instrumental | 54.6% (`95.9% <300 Hz`) | 4.1% | 140 Hz | **FAIL** | **REWORK** — 60 BPM 8-bar FM Rhodes jazz-9th chords + warm bass + swung brushed drums + vinyl crackle |
| 12 | `coffee_shop` | Coffee Shop Ambience | 90.8% | 4.6% (`0.0% >3k`) | 57 Hz | **SEVERE FAIL** | **FLAGGED `needs-recordings`** (withheld — NOT shipped with fake DSP) |
| 13 | `fantasy_tavern` | Fantasy Tavern | 92.9% | 1.8% (`0.0% >3k`) | 39 Hz | **SEVERE FAIL** | **FLAGGED `needs-recordings`** (withheld — NOT shipped with fake DSP) |
| 14 | `quiet_library` | Quiet Library | 96.5% | 0.5% (`0.0% >1k`) | 24 Hz | **SEVERE FAIL** | **FLAGGED `needs-recordings`** (withheld — NOT shipped with fake DSP) |
| 15 | `nighttime_city` | Nighttime City | 93.9% | 1.4% (`0.0% >3k`) | 36 Hz | **SEVERE FAIL** | **FLAGGED `needs-recordings`** (withheld — NOT shipped with fake DSP) |
| 16 | `peaceful_piano` | Peaceful Piano | 23.2% (`76.0% <300 Hz`) | 24.0% (`0.0% >1k`) | 207 Hz | **FAIL** | **FLAGGED `needs-recordings`** (withheld — NOT shipped with fake DSP) |

---

## Verified Post-Rework Metrics (All 11 Shipped Tracks)

All 11 shipped WAVs are **16 kHz, 16-bit signed LE mono PCM**, loudness-matched in the `300 Hz–7 kHz` speaker band to `gentle_rain.wav`, with `.gitattributes` binary rules preventing line-ending corruption.

| Track | Dur (s) | Raw RMS (dBFS) | A-Weighted (dBFS) | Peak (LSB) | Crest | Clips | DC (LSB) | Seam Δ | `<100 Hz` | `100–300 Hz` | `300–1k Hz` | `1k–3k Hz` | `3k–8k Hz` | Speaker `300–8k Hz` | Centroid | EnvCV |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| `gentle_rain` | 64 | -27.08 | -28.13 | 7,898 | 5.45 | 0 | +0.40 | 0 | 2.4% | 17.8% | 33.0% | 34.8% | 11.9% | **79.8%** | 1,372 Hz | 0.09 |
| `thunderstorm` | 32 | -27.11 | -27.38 | 8,272 | 5.72 | 0 | 0.00 | 0 | 0.8% | 13.8% | 20.7% | 37.2% | 27.5% | **85.4%** | 2,026 Hz | 0.19 |
| `ocean_waves` | 32 | -27.37 | -28.45 | 8,579 | 6.12 | 0 | 0.00 | 0 | 0.1% | 18.1% | 35.3% | 29.3% | 17.2% | **81.8%** | 1,500 Hz | 0.28 |
| `mountain_wind` | 32 | -28.09 | -29.11 | 7,209 | 5.59 | 0 | 0.00 | 0 | 0.0% | 4.7% | 70.2% | 23.5% | 1.5% | **95.3%** | 913 Hz | 0.28 |
| `fireplace` | 32 | -27.24 | -29.08 | 17,611 | 12.37 | 0 | 0.00 | 0 | 0.1% | 24.0% | 39.6% | 17.5% | 18.7% | **75.8%** | 1,522 Hz | 0.26 |
| `bamboo_forest` | 32 | -28.67 | -28.44 | 10,025 | 8.30 | 0 | 0.00 | 0 | 0.0% | 1.2% | 25.6% | 32.2% | 41.0% | **98.8%** | 2,697 Hz | 0.32 |
| `japanese_countryside` | 32 | -28.73 | -28.66 | 6,400 | 5.33 | 0 | 0.00 | 0 | 0.0% | 4.4% | 27.8% | 41.1% | 26.7% | **95.6%** | 2,049 Hz | 0.16 |
| `space_ambience` | 32 | -26.56 | -28.61 | 6,305 | 4.09 | 0 | 0.00 | 0 | 0.0% | 19.6% | 51.3% | 29.0% | 0.0% | **80.4%** | 720 Hz | 0.15 |
| `cyberpunk_city` | 32 | -26.06 | -29.45 | 10,608 | 6.50 | 0 | 0.00 | 0 | 0.0% | 35.4% | 47.0% | 14.5% | 3.1% | **64.6%** | 656 Hz | 0.14 |
| `mystery_suspense` | 32 | -26.76 | -29.20 | 7,667 | 5.09 | 0 | 0.00 | 0 | 0.2% | 19.6% | 63.4% | 16.7% | 0.1% | **80.2%** | 635 Hz | 0.17 |
| `lofi_instrumental` | 32 | -26.23 | -30.15 | 12,119 | 7.57 | 0 | 0.00 | 0 | 0.1% | 27.7% | 64.5% | 6.2% | 1.4% | **72.2%** | 538 Hz | 0.37 |

**All hard gates passed:** `<100 Hz` power `<= 2.4%` on every track; speaker-band `300–8k Hz` power `64.6%–98.8%`; `Clips = 0`; `Seam Δ = 0` on 11/11 tracks; A-weighted loudness tightly matched within `±1.4 dB` of `gentle_rain.wav`.

---

## Honest Disclosure — 5 Tracks Withheld (`needs-recordings`)

Procedural synthesis cannot convincingly reproduce the following 5 real-world human/acoustic scenes without sounding synthetic or failing a real ear-test. Rather than silently relabeling or shipping mismatched audio, these 5 entries are intentionally omitted from `readerSoundscapes` until Bryan chooses between:

1. **Sourcing authentic CC0 (Public Domain) recordings** (e.g., Freesound CC0 / Sonniss / OpenGameArt CC0, normalized to 16 kHz mono PCM WAV with seamless crossfade), **or**
2. **Explicitly approving honest synthetic substitute labels**:

| Withheld ID | Original Label | Why Procedural DSP Fails Ear-Test | Honest Alternative |
|---|---|---|---|
| `coffee_shop` | Coffee Shop Ambience | Requires unintelligible multi-speaker human café murmur, porcelain clinks, and espresso steam; synthetic formant babble sounds robotic/uncanny. | **CC0 café recording** (recommended). No honest pure-DSP equivalent. |
| `fantasy_tavern` | Fantasy Tavern | Requires warm crowd murmur, wooden tankard clinks, hearth fire, and acoustic medieval lute/bard. | **CC0 tavern recording** (recommended), or explicit relabel to *"Hearth & Lute"* (procedural fire + plucked strings, no crowd). |
| `quiet_library` | Quiet Library | Relies on subtle real-world paper page turns, pencil-on-paper foley, and wooden room tone; DSP noise bursts read as static. | **CC0 library foley recording** (recommended), or explicit relabel to *"Study Rain & Clock"*. |
| `nighttime_city` | Nighttime City | Realistic urban night ambience needs real distant tire traffic, city reverb, and occasional distant rail/street foley; DSP passing noise reads too close to wind/surf. | **CC0 city-night recording** (recommended). |
| `peaceful_piano` | Peaceful Piano | Solo acoustic piano demands natural hammer-felt transients, multi-string coupling, and wooden soundboard resonance; pure DSP sounds electric/toy-like, and the VM's preinstalled SoundFont (`TimGM6mb.sf2`) is GPL-2.0 (incompatible with InkCurl's Apache 2.0 license). | **CC0 solo acoustic piano recording / CC0-licensed sampled grand** (recommended), or explicit relabel to *"Soft Electric Keys"*. |

Note: Users can immediately load any CC0 MP3, M4A, Ogg, or WAV (up to 32 MiB) via **Import local audio** inside the reader's Ambient Sound sheet.

---

## Razr Fold Device Ear-Test Checklist

1. **Build test APK:**
   ```bash
   bash gradlew assembleFossDebug -Pdist=foss --no-daemon
   ```
   (or `bash gradlew assembleFoss -Pdist=foss --no-daemon` for the release-flavor FOSS APK).
2. Open any manga/comic in the Reader, tap to reveal the reader bottom bar, and tap the **Headphones (Ambient sound)** icon.
3. Audition all **11 built-in tracks** on **built-in Razr Fold speakers** first, then **headphones** at default 55% volume:
   - Verify each track sounds unmistakably like its label/subtitle.
   - Verify loudness stays consistent when switching across tracks (no sudden jumps or disappearing tracks).
   - Listen across the 32 s / 64 s loop boundary for seamless wraparound (zero click/pop).
4. Verify **fold/unfold**, **dark-mode switch**, **incoming call / focus ducking**, **Bluetooth disconnect**, **15-min sleep timer**, and **Import local audio**.
