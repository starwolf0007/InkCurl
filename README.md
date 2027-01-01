<div align="center">

<img src="./.github/assets/inkcurl-icon.png" alt="InkCurl icon" width="96"/>

# InkCurl

### Art first, everything else second

[![Latest release](https://img.shields.io/github/v/release/starwolf0007/InkCurl?label=Download&labelColor=27303D&color=0877d2)](https://github.com/starwolf0007/InkCurl/releases/latest)
[![License: Apache-2.0](https://img.shields.io/github/license/starwolf0007/InkCurl?labelColor=27303D&color=0877d2)](/LICENSE)

*Requires Android 8.0 or higher.*

</div>

<p align="center">
  <img src="./.github/assets/demo.webp" alt="Turning manga pages on an unfolded foldable with InkCurl's page curl" width="360"/>
</p>

InkCurl is a manga and comics reader made for foldable phones and big tablets — the devices where the art finally has room. It opens straight into your library, shows every cover whole and at its real shape, and turns pages with a curl that follows your finger like paper.

This is a personal project, built first for my own devices (a Motorola Razr Fold and TCL NXTPAPER tablets) and shared as-is. No analytics, no accounts, nothing to sign up for. Sanitized crash reporting is on by default and can be turned off in Settings.

> **New name, same app.** This project was previously my fork of Foldchiyomi, published here as `starwolf0007/Foldchiyomi`. The repo was renamed, not replaced: your installed app, library, and settings carry over, and old links redirect here. See **Built on Foldchiyomi** below — that credit is permanent.

## Your library, up front

- **Opens to My Library.** No home-screen detour — the first thing you see is your books. (Prefer the classic start? There's a switch in **Settings → Appearance**.)
- **Big covers, shown whole.** Covers render at their true shape — a slim manga volume, a floppy single issue, a thick compendium — and the artwork is **never cropped** to fit a grid. If a cover looks cut, that's a bug, not a design choice.
- **State stays off the art.** Unread counts and download state live in small caption pills under the cover, not stamped across the artwork.
- **Continue Reading** picks up at your next unread chapter, with enough context to know where you left off.
- **Get New Stories** is search-first: type a title, find it, keep it. (It's called that because that's what they are — stories.)
- **Your Magazines** get their own section below the grid, kept separate from manga and comics, the way a magazine rack is separate from a bookshelf.

## The page curl

The heart of InkCurl, inherited from Foldchiyomi (see Credits): a page turn that behaves like a real sheet of paper, rendered on the GPU with WebGPU.

- **Grab the edge or a corner.** The page rolls over under your finger. Pull from a corner and it folds diagonally; pull from the middle of the edge and it folds straight.
- **You see the back of the sheet.** In a two-page spread, the back of the leaf is the next spread's page landing into place, like a real book. On a single page, the print shows faintly through the paper.
- **Real shadows.** The rolled paper casts a shadow on the page it uncovers, and the folded flap casts one on the page beneath it.
- **Every direction.** Going back plays the same curl in reverse, right-to-left manga is mirrored, and taps or volume keys curl the page from the bottom corner.
- **Native and fast.** It runs entirely on the GPU (WebGPU via Dawn) inside the reader's own renderer, not as a video overlay or a screenshot trick. That keeps it smooth at your screen's full refresh rate.
- **Sound, if you like.** A soft paper flip with every turn, off by default. It plays as a system sound, so silent mode keeps it quiet.

It is the default page transition. You can pick another one, or turn animations off, in the reader settings.

## Made for folding

- **Unfolded: a two-page spread**, stretched edge to edge like an open book. **Folded: one page**, fitted to the smaller screen.
- **Folding mid-chapter doesn't lose your place.** Your position and zoom are remembered across the fold; pages you deliberately zoomed or panned stay exactly as you left them.
- **Trim page margins** (optional): pages with big empty borders can have them trimmed so the art fills more of the screen — Off, Safe, or Aggressive, settable per series.

## Bubble zoom

<p align="center">
  <img src="./.github/assets/bubble-zoom.webp" alt="Double-tapping speech bubbles to open them enlarged over the page" width="360"/>
</p>

Double-tap a speech bubble and it lifts off the page, enlarged, the way Google Play Books does it. The rest of the page stays where it is, and a tap anywhere puts the bubble back.

The enlarged bubble is upscaled by ArtCNN, a small neural network for line art that runs on the phone's GPU, and cleaned up: paper to white, ink to black. Lettering stays crisp even on low-quality scans.

It finds the bubble right on your phone, from the page itself: the light paper inside a dark outline, with lettering in it. That covers most manga, and Western comics' speech bubbles and narration boxes too. Text without a bubble and bubbles with no outline aren't picked up, and there double-tap zooms in as usual.

While a bubble is open, swipe down for the next bubble and up for the previous, in reading order, or tap any bubble to jump to it. Prefer a long press to a double tap? Pick it under **Bubble zoom gesture**. And with **Zoom to panel** on, the same gesture on artwork zooms the page to the panel under it.

Don't want it? Turn it off in **Settings → Reader → Paged → Bubble zoom**, or from the reader's settings sheet.

## Reading direction, per series

Open a series for the first time and InkCurl asks how it reads — right to left for manga, left to right for comics — and remembers it for that series. A mixed library just works; you never fight a global setting.

## Keep, not just save

Saving a book and downloading it used to be two separate ideas that were easy to mix up. In InkCurl there's one button: **Keep**.

Tap **Keep** and a single sheet asks how much you want on the device — just keep it in your library, keep it and download the next chapters, or keep it and download everything unread. Your choice becomes the default (the sheet pre-ticks "don't ask again"), so after the first time, keeping a book is one tap.

## Everything else is Mihon

Your library, extensions and extension repositories, trackers, backups, categories and downloads all work exactly as they do in Mihon. You can restore a Mihon backup into InkCurl. It installs next to Mihon rather than replacing it.

To add an extension repository, open **Settings → Browse → Extension repos** and paste the repository's index URL.

## Download and updates

Get the APK from the [latest Release](https://github.com/starwolf0007/InkCurl/releases/latest):

- `InkCurl-<version>-arm64-v8a.apk` is for almost every modern phone.
- `InkCurl-<version>-universal.apk` works on any device if you're not sure.

First install: download the APK above and open it. After that, **the app updates itself** — it checks this repo's Releases and tells you when a new one is out (**More → About → Check for updates**). Every release is signed with the same key, so updates install over the previous version, library and settings intact.

Coming from my earlier Foldchiyomi-named releases (from this repo, when it was `starwolf0007/Foldchiyomi`)? InkCurl installs right over them — same app, new name.

Coming from GarrettKK's Foldchiyomi? That's a different signing key, so Android won't install InkCurl over it. Back up in his app, uninstall, install InkCurl, and restore. Sorry for the extra steps — that's Android's rule, not a choice.

## Privacy

- **No analytics. Sanitized crash reporting is on by default.** Builds configured with Firebase Crashlytics send sanitized JVM crash reports by default (with paths, URLs, credentials, hosts/IPs, and free-text messages stripped). You can turn it off anytime in **Settings → Advanced**.
- **No accounts or servers of our own.** InkCurl doesn't phone home.
- **Network traffic is only what you ask for.** That means the sources and extension repositories you add, the trackers you log into, the update check, which asks GitHub for this repository's latest release, and, if you turn sync on, the sync file saved to a folder you choose (for example in Google Drive).
- **Builds are public.** Releases are built by GitHub Actions from this repository's source, and you can read each build's workflow and logs.

## Honest disclaimer

InkCurl is a personal project, built for my own foldable and tablets and shared in case it's useful to anyone else. It hasn't been through the kind of review Mihon's own code gets. Please report bugs in [Issues](https://github.com/starwolf0007/InkCurl/issues), not to the Mihon team or to GarrettKK: neither of them supports this fork.

## Found a bug?

Open an [issue](https://github.com/starwolf0007/InkCurl/issues/new/choose), please, rather than a Reddit comment: comments get lost, issues get fixed. Say which device you're on, which version of InkCurl, and what you were reading when it happened. A screenshot or a screen recording helps a lot.

## Building

Use the checked-in Gradle wrapper, the Android SDK/NDK in the [version catalog](gradle/mihon.versions.toml), and JDK 25 to match current CI (local JDK 21 is not verified for the current wrapper).

```sh
bash gradlew assembleFoss -Pdist=foss --no-daemon
```

The FOSS APKs are written to `app/build/outputs/apk/foss/`. For a test APK from a feature branch, use the manually dispatched [test APK workflow](.github/workflows/build-apk.yml) and download its artifact. Development PRs target `personal-main`. Read [CONTRIBUTING.md](CONTRIBUTING.md) for build, environment setup cautions, signing and upgrade checks; [AGENTS.md](AGENTS.md) and [PROJECT_MEMORY.md](PROJECT_MEMORY.md) describe development rules and compatibility.

Only Bryan authorizes merges and releases. Pushing a matching `v*` tag triggers [the release workflow](.github/workflows/release.yml); see the owner-only release checklist in CONTRIBUTING. Current release notes and checksums are on [GitHub Releases](https://github.com/starwolf0007/InkCurl/releases).

## Built on Foldchiyomi — credits

InkCurl would not exist without other people's work, and the biggest share is not mine:

- **[Foldchiyomi](https://github.com/GarrettKK/Foldchiyomi) by [GarrettKK](https://github.com/GarrettKK)** — the original project this is built on. Garrett took Mihon and made it for foldables, and created the thing people remember it for: the **WebGPU page curl** that follows your finger, along with bubble zoom and the cover-on-the-cover-screen work. InkCurl started as a fork of his project and still stands on it. If you like the page turn, that's his. Go star his repo.
- **[Mihon](https://github.com/mihonapp/mihon) and the Tachiyomi project**, Apache-2.0: the whole app underneath — library, reader core, extensions, downloads, backups.
- **[webgpuviewer](https://github.com/mpreg-ca/webgpuviewer) by w**, MIT: the WebGPU page viewer the curl is built into. It is carried in-tree as the `:webgpuviewer` module, taken from upstream tag 49, with its license in [`webgpuviewer/LICENSE`](webgpuviewer/LICENSE). Its prebuilt native library `libresize.so` is taken from the published 49 AAR at build time.

What InkCurl adds on top: Library Home (opens to My Library, big true-shape covers), the Keep model for saving + downloading, the library polish and theming pass, fold-aware reading that survives the fold without losing your place, and tuning for the Razr Fold and TCL NXTPAPER tablets.

InkCurl is not affiliated with or endorsed by the Mihon project or by GarrettKK. The developer(s) of this application have no affiliation with the content providers available, and this application hosts zero content.

```
Copyright © 2015 Javier Tomás
Copyright © 2024 Mihon Open Source Project

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
