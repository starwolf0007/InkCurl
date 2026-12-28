# Changelog

This file preserves historical release notes. For current versions, release notes and downloadable assets, see [InkCurl GitHub Releases](https://github.com/starwolf0007/InkCurl/releases). For the changes it inherits from Mihon, see [Mihon's changelog](https://github.com/mihonapp/mihon/blob/main/CHANGELOG.md).

*Versions up to v1.8.4 were released under the name Foldchiyomi.*

## [v1.8.6]

### Added
- **Edit info can fill from MangaUpdates.** The fill search in Edit info used to ask only your signed-in trackers — and dead-ended if none were signed in. It now also searches **MangaUpdates**, which needs no account, so the search always works. Picking one of its matches can fill the **genres** (the first source that can), and its credits are labelled per person, so the author lands in Author and the artists land in Artist instead of one mixed list. Its status arrives as a sentence and is matched to the nearest app status the same way tracker wording already was; unmatched wording leaves your status alone. The release year is deliberately not imported — the app has nowhere to keep one yet. A fill only changes the form: nothing is saved until you tap Save, and your locked fields are never overwritten by a search. When both kinds of results appear, they sit under their own headings — **From your trackers** and **From MangaUpdates**.
- **Next Chapter, No Surprises (Smart Downloads, first piece).** The end of a chapter now says in plain words whether the next one is ready — **"Next chapter is downloaded"**, **"Downloading next chapter… 42%"**, **"Next chapter is waiting to download"**, or **"Next chapter is not downloaded"** — instead of leaving you to swipe into a spinner. When it isn't downloaded, a **Download next chapter** button on the page queues it up while you stay put; the words then flip through waiting and the percentage to "downloaded" live. If that chapter's download failed before, the same button is the retry. Works in all three readers — pager, webtoon, and the WebGPU reader, whose drawn end-of-chapter page gained a real tappable button for this. One exception: the WebGPU reader's long-strip (continuous) mode scrolls straight through that page, so it shows the status line only.

### Not in this release
- The rest of Smart Downloads — finding and fixing broken downloads, and pre-loading the next chapter's first pages — is still being built and is **not** in v1.8.6.

## [v1.8.5]

### Added
- **Your library is the home screen now.** The app opens straight into My Library — big covers, each shown whole in its own true shape instead of squeezed into one box and cropped. Chips across the top (All, Manga, Comics) filter the grid by where a book comes from, **Your Magazines** get their own section below the grid (long-press a book and choose "Mark as magazine"), and **Continue Reading** at the top opens the reader at your next unread chapter. Browse is now **Get New Stories**: one search box up front, and with the Comics chip on it only searches comics sources. Prefer the old start? There's a switch in **Settings → Appearance**.
- **Keep replaces the heart.** Saving a book and downloading it used to be two separate ideas that were easy to mix up — the heart only ever saved; it downloaded nothing. Now there's one button, **Keep**: the first time, a single sheet asks how much you want on the device (just keep it, keep + download the next chapters, or keep + download everything unread), with "don't ask again" pre-ticked, so after that, keeping a book is one tap that does what you chose. Every kept book says what it does in words under its buttons. Keep also appears as a chip in History, on books you sampled but never saved.
- **Updates groups chapters under their book.** No more nine identical rows in a row: each book gets one entry with its whole cover, a pill saying how many new chapters it has, and one **Download all** button for the whole book. Chapters sit indented underneath — newest three showing, with a "Show all" row when there's more — and each keeps its own download button. Grouping is per day section.
- **More is a dashboard now.** A summary card at the top (InkCurl, the version, how many titles are in your library and how many chapters you've downloaded), then grouped cards: **Reading** (Downloaded only, Incognito), **Downloads** (the download queue with its live state), **Library** (Categories, Statistics), and **App** — with Settings first instead of buried seventh. Everything that was on the old screen is still there and goes to the same place.

### Changed
- **One look across all five screens.** Library, Get New Stories, History, Updates and More now share one theme: a warm paper background, a floating frosted-glass pill over the Library chips, selected chips filled in dark ink, and covers shown whole in their true shape on every screen, History and Updates rows included. Unread and download counts moved off the artwork into small pills in the captions underneath. Labels can't get cut off: the bottom bar says **New Stories** (short enough to always fit) and the tabs inside Get New Stories size themselves. Continue Reading cards are roomier and say where you actually stopped — "You left off · Ch. 12 · p. 34". Get New Stories opens onto **Jump back in** — books you sampled recently but never saved — instead of a big empty space, and History rows have bigger covers, one clear line on every row, and no trash can on every row (long-press to delete).
- **The app is called InkCurl now.** Same app, same signing key — this release installs over the old one, library and settings intact. The repository was renamed in place from `starwolf0007/Foldchiyomi` to `starwolf0007/InkCurl`; old links and installed apps' update checks redirect here. GarrettKK's Foldchiyomi stays credited as the foundation — see the README's credits section.

## [v1.8.4]

### Fixed
- **Folding or unfolding no longer loses your place or your spread.** The reader now survives the fold in place: it remembers exactly where every page was, re-fits only pages you hadn't touched, and single pages re-fit to the smaller screen when you fold closed. A page you deliberately zoomed or panned stays exactly as you left it.

### Added
- **Trim page margins.** Pages with big empty borders can have those borders trimmed so the artwork fills more of the screen. **Settings → Reader → Trim page margins**: Off, Safe (gentle — the default), or Aggressive (per-series only). The trim is measured per page half, locked in per chapter so pages don't jump around as you read, works in two-page spreads, and a page is never trimmed past its own measured borders.

## [v1.8.3]

### Fixed
- **The cover on the cover screen crashed the reader** when the phone took the outer screen back and offered it again, as around the notification shade or an app switch: the new window sometimes came before its display. It is now tried again a moment later instead.
- Fixed a crash when tapping in the long strip reader as it closed ([@AntsyLich](https://github.com/AntsyLich))
- Fixed long strip side padding being counted in zoom bounds ([@WizaHX](https://github.com/WizaHX)) ([#4072](https://github.com/mihonapp/mihon/pull/4072))
- Fixed WebView crashing for sources that set an Origin header ([@AntsyLich](https://github.com/AntsyLich))
- **Dragging a page turn works better**: dragging backwards by a corner no longer strands or flickers the lifted corner, and a slow drag now turns the page instead of snapping back — the distance needed no longer depends on the screen size ([@arprge](https://github.com/arprge))
- **Download queue that never started.** If the queue still held old items, adding chapters (for example with **All chapters**) did not start the downloader, so nothing showed progress and nothing finished. It now starts whenever it is stopped.
- Download worker no longer spins at full CPU while downloads run.
- One chapter's download problem no longer fails the whole download queue
- Pausing downloads now sticks — queueing new chapters no longer restarts them
- Download All from the library now respects your scanlator filter, like the series page does

### Changed
- Housekeeping: removed dead translations, unused code and leftover files that nothing referenced — nothing about how the app works has changed
- Removed the leftover Firebase telemetry scaffolding — this build has never sent analytics, and the Firebase code and libraries are now gone from the project
- Update checks now look for new versions of this fork, not the original project
- Update the sources with the most entries first during library updates ([@AntsyLich](https://github.com/AntsyLich))

### Improved
- **Pages now load in parallel, and the next chapter preloads while you read**, so page turns stall less on big spreads. On mobile data, loading stays near the page you are reading unless you turn off **Settings → Reader → Load ahead only on Wi-Fi** ([@AntsyLich](https://github.com/AntsyLich))

### Added
- **Download all chapters, read ones too.** The download menu on a series page, and the one in the library's multi-select bar, now has **All chapters, read ones too**. It queues every chapter that is not downloaded yet, so a finished comic can be kept whole for offline reading. Chapters already downloaded or queued are skipped.
- **Several chapters download at once from one source.** Downloads used to run one chapter at a time per source, so a whole comic took very long. Settings → Downloads has a new **Concurrent chapters per source** slider (default 3, up to 10).

## [v1.8.1] - 2026-10-27

### Fixed
- **The reader crashed on opening in 1.8.0**, on every device. The WebGPU library the build pulls in had been republished upstream with a native library that no longer matched its classes; the build now carries its own, checked copy.

## [v1.8.0] - 2026-10-27

### Added
- **The cover on the cover screen.** While the phone lies open, its outer screen shows the cover of what you're reading, like a book's cover facing out. Off by default: **Settings → Reader → Cover on the cover screen**. It uses Android 14's dual-screen mode, so it needs a foldable that offers its outer screen to apps; the phone takes the screen back when it folds or saves power.
- **Page turn sound.** A soft paper flip as a page turns over, off by default: **Settings → Reader → Paged → Page turn sound**, or the reader's settings sheet. It plays as a system sound, so silent mode mutes it.

## [v1.7.1] - 2026-10-16

### Fixed
- **Swiping through bubbles picked up faces, gloves and other white bits of the art.** A bubble found for the sequence now has to hold lettering: a few marks of about one height, side by side. Tapping a bubble is unchanged.
- **Swiping from a tapped bubble jumped elsewhere** when the sequence hadn't found that bubble itself. It is now placed in the order like the rest.
- **Swipe down for the next bubble**, up for the previous: reading runs down the page.

## [v1.7.0] - 2026-10-15

### Added
- **Swipe from bubble to bubble.** With a bubble open, swipe up for the next one and down for the previous, in reading order: right to left for manga, left to right for comics, panel by panel. Past the last one, it closes. The order is read off the page's panels, so an unusual layout can trip it; a tap on any bubble puts it right.
- **Bottom edge menu**, a new tap zone layout: only the bottom edge of the screen opens the menu, and a tap anywhere else does nothing. For reading with bubble zoom and no tap-to-turn, where a missed bubble used to bring the menu up.

## [v1.6.0] - 2026-10-15

### Added
- **Zoom to panel.** Settings → Reader → Paged → Zoom to panel, or the switch in the reader's sheet. The bubble gesture on artwork then zooms the page to frame the panel under it; another one zooms back out. It finds panels by the white gutters between them, so it skips borderless panels and dark pages, where it zooms in as usual.

### Improved
- **Tap another bubble while one is open** and it opens in its place. A tap on the open bubble, or anywhere else, closes it as before.
- **The icon's colours are inverted:** a light book on navy, rather than navy on paper.

### Fixed
- **Bubble zoom by long press opened the page menu instead.** A held finger jitters a pixel or two, which started a page turn a hair wide; that stopped the bubble opening. The press now takes the gesture and undoes the jitter.
- Zooming to a panel is paced like the double tap zoom, so the way in and the way out match at every animation speed setting.
- The bubble zoom gesture can be picked in the reader's own settings sheet too.

## [v1.5.0] - 2026-10-08

### Added
- **A new icon**, designed by a reader from the community: an open book of panels, with a speech bubble saying 折.
- **Shift spread pages.** A button in the reader's bottom bar, shown in two-page view, pairs the chapter's pages the other way round, for a chapter whose first page is half of a spread rather than a lone cover.
- **Fit height and original size apply to two-page spreads.** Pick them under scale type, and a spread grows past the screen's width, to pan.
- **Bubble zoom by long press.** Settings → Reader → Paged → Bubble zoom gesture. A long press that finds no bubble opens the page menu as before.

### Improved
- Bubble zoom opens faster, and follows the double tap animation speed setting: Fast and No animation apply to it too.
- In two-page view, a bubble cut by the seam between the pages now opens; before, touching the page's inner edge disqualified it.

## [v1.4.0] - 2026-10-02

### Added
- An empty library now shows how to read comics already on your phone, in three steps with a picture of the folder layout, and buttons to open Local source and the storage folder setting.

### Changed
- Reading modes have names that say what they're for: **Right to left (Manga)**, **Left to right (Comics)** and **Long strip (Webtoon)**.

## [v1.3.2] - 2026-10-01

### Fixed
- Reader settings that did nothing now work, or are hidden where they can't. Some were left over from Mihon's older readers and never reached Foldchiyomi's.
  - **Double tap to zoom** can be turned off in the paged reader too, and the webtoon switch now works. Bubble zoom still opens bubbles with it off.
  - **Double tap animation speed** applies.
  - **Animate page transitions** off turns page turns into a cut.
  - In the webtoon modes, tap zones, inverted tapping and crop borders follow the **Webtoon** section's settings, as the settings screen says they do.
  - Hidden while the high-quality renderer is on, since it has no use for them: splitting and rotating wide pages, webtoon side padding (the reader's own page width slider replaces it) and the menu-hide sensitivity. Scale type lists only the types it supports, and notes that a two-page spread always fits the screen.
  - **Dual page view** is in Settings → Reader → Paged as well as in the reader's sheet.

## [v1.3.1] - 2026-10-01

### Improved
- Bubble zoom works on Western comics. Their lettering is denser and runs into the bubble's outline, bubbles get joined together, and some have spiky outlines; most of those were skipped. On a page of *Batman: Year One*, 25 of 26 bubbles and narration boxes now open, up from 11, while lettering laid straight over artwork still doesn't.

### Fixed
- Turning a single page with a black reader background showed the back of the sheet almost black. It's paper-white again, with the print showing faintly through.

## [v1.3.0] - 2026-10-01

### Added
- Dual page view has a new **When unfolded** mode, now the default: two pages on a foldable's inner screen, one page on its cover screen, switching by itself as you fold and unfold. Pick it under the reader's settings, **Dual page view**.
- The first time you open a series, the reader asks how it reads: right to left for manga, left to right for comics, vertical or webtoon. The answer is saved for that series. Turn it off with **Don't ask again**, or under **Settings → Reader → Ask for each new series**.

## [v1.2.0] - 2026-10-01

### Improved
- Bubble zoom is sharper and cleaner. The bubble is enlarged with ArtCNN, a small neural network made for upscaling line art that runs on the phone's GPU, so lettering gets real edges instead of blur. The paper is cleaned to white and the ink to black, which clears up the grey haze and JPEG noise of low-quality scans. Colour is left alone.
- Bubble zoom can be turned off: **Settings → Reader → Paged → Bubble zoom**, or in the reader's own settings sheet.

## [v1.1.0] - 2026-10-01

### Added
- Bubble zoom: double-tap a speech bubble and it lifts off the page, enlarged and sharp, the way Google Play Books does it. Tap anywhere to put it back. Where the tap isn't on a bubble, double-tap zooms in as before.

## [v1.0.0] - 2026-09-30

First release. Based on Mihon 0.20.4 with its unreleased changes as of late September 2026.

### Added
- Interactive page curl, the default page transition. Grab a page by its edge or corner and it rolls over after your finger, showing the back of the sheet and casting shadows. It works in single-page and two-page spreads, backward, and right-to-left.
- Foldchiyomi identity: name, `app.foldchiyomi` package, the 折 icon and a monochrome themed icon.
- Signed releases on GitHub, with in-app update checks against this repository.

### Changed
- Two-page spreads are on by default.

### Removed
- Firebase analytics and crash reporting: never included in any build.

[v1.2.0]: https://github.com/GarrettKK/Foldchiyomi/releases/tag/v1.2.0
[v1.1.0]: https://github.com/GarrettKK/Foldchiyomi/releases/tag/v1.1.0
[v1.0.0]: https://github.com/GarrettKK/Foldchiyomi/releases/tag/v1.0.0
