package eu.kanade.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.presentation.manga.components.COVER_PLACEHOLDER_ASPECT
import eu.kanade.presentation.manga.components.MangaCoverNatural
import eu.kanade.tachiyomi.ui.main.CoverSplashController
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import logcat.LogPriority
import logcat.logcat
import tachiyomi.domain.family.CoverSplashContent
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.asMangaCover

/**
 * The book-open cover splash (gap round 2, item 4): a full-screen warm-paper
 * surface with the opened book's cover at its true aspect, shown while the
 * destination prepares and cross-faded out.
 *
 * Family Mode is a hard gate, enforced before composition: the cover model
 * is only composed when [content] is [CoverSplashContent.COVER], which the
 * caller derives from [FamilyModeGate.splashContent]. A blocked title gets
 * the bare paper surface — no cover, no title, no placeholder art.
 */
@Composable
fun BookCoverSplash(
    cover: MangaCover?,
    content: CoverSplashContent,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        if (content == CoverSplashContent.COVER && cover != null) {
            var aspect by remember(cover.mangaId) { mutableFloatStateOf(COVER_PLACEHOLDER_ASPECT) }
            MangaCoverNatural(
                data = cover,
                aspectRatio = aspect,
                modifier = Modifier
                    .fillMaxHeight(SPLASH_COVER_HEIGHT_FRACTION)
                    .padding(horizontal = 48.dp, vertical = 24.dp),
                onAspectLearned = { learned -> aspect = learned },
            )
        }
    }
}

private data class CoverSplashState(
    val manga: Manga?,
)

/**
 * Navigation-layer host: watches the root [Navigator] and splashes the
 * cover of a book whose [MangaScreen] was just pushed (Library grid /
 * Shelf / deck, title card, History, Updates, browse — every push lands
 * here). Back-navigation (stack shrink) never splashes.
 *
 * Restored screens are distinguished from new opens by saveable state:
 * after a configuration-change recreation the navigator replays the same
 * top screen, but [previousStackSize] and [lastSplashedMangaId] survive,
 * so the replay is recognised as a restore — the [CoverSplashController]'s
 * time window alone cannot tell a restore from a genuine re-open once the
 * window lapses. The splash state is keyed to the current destination:
 * a new push clears the previous book's state before its lookup starts,
 * so the old cover can never render over the new book's screen.
 *
 * The gate is live, not sampled once: collecting [FamilyModeGate.snapshot]
 * recomposes this host whenever the policy or source classifications
 * change, the stored title itself is observed for metadata refreshes,
 * and the content decision is re-derived on every recomposition —
 * a title that loses eligibility mid-splash drops its cover immediately.
 */
@Composable
fun CoverSplashHost(
    navigator: Navigator,
    gate: FamilyModeGate,
    getManga: GetManga,
    controller: CoverSplashController,
    modifier: Modifier = Modifier,
) {
    var state by remember { mutableStateOf<CoverSplashState?>(null) }
    var visible by remember { mutableStateOf(false) }
    var previousStackSize by rememberSaveable { mutableIntStateOf(navigator.items.size) }
    var lastSplashedMangaId by rememberSaveable { mutableLongStateOf(-1L) }
    val gateSnapshot by gate.snapshot.collectAsState()

    val lastItem = navigator.lastItem
    LaunchedEffect(lastItem) {
        val stackSize = navigator.items.size
        val screen = lastItem as? MangaScreen
        // A shrinking stack is back-navigation — never a new open, even
        // when the revealed book differs from the last one splashed. A
        // growing stack is a push; a same-size stack with a different book
        // is a replacement open.
        val isNewOpen = screen != null && stackSize >= previousStackSize &&
            (stackSize > previousStackSize || screen.mangaId != lastSplashedMangaId)
        previousStackSize = stackSize

        if (screen == null || !isNewOpen) {
            visible = false
            return@LaunchedEffect
        }
        if (!controller.shouldShow(screen.mangaId)) {
            visible = false
            return@LaunchedEffect
        }

        // Clear the previous destination's splash before the lookup: while
        // the new title loads, nothing of the old one may render.
        state = null
        visible = false

        val manga = getManga.await(screen.mangaId)
        state = CoverSplashState(manga = manga)
        lastSplashedMangaId = screen.mangaId
        visible = true
        delay(SPLASH_DURATION_MS)
        visible = false
        // Once the exit fade has run, release the title: the observer
        // below keys off the held state, and holding it indefinitely
        // would keep a query alive on a title the user has left (whose
        // row can even be deleted — see the observer's catch).
        delay(SPLASH_FADE_OUT_MS.toLong())
        if (state?.manga?.id == screen.mangaId) {
            state = null
        }
    }

    // The eligibility decision follows the CURRENT stored title, not the
    // copy resolved at open: a background metadata refresh that blocks
    // the title mid-splash (e.g. an author becoming a parent-blocked
    // keyword) swaps the retained manga for the fresh one, and the
    // content decision below re-derives — the cover drops to the neutral
    // surface. The display timer above is keyed to the navigation event,
    // so this never restarts it.
    val stateMangaId = state?.manga?.id
    LaunchedEffect(stateMangaId) {
        val id = stateMangaId ?: return@LaunchedEffect
        getManga.subscribe(id)
            // subscribeToOne throws when the observed row is deleted
            // (e.g. the clear-database flow): the splash keeps its last
            // copy for its remaining moments instead of crashing.
            .catch { e ->
                if (e is CancellationException) throw e
                logcat(LogPriority.WARN) { "Cover splash title observer stopped: ${e.message}" }
            }
            .collect { fresh ->
                if (state?.manga?.id == id) {
                    state = state?.copy(manga = fresh)
                }
            }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(SPLASH_FADE_IN_MS)),
        exit = fadeOut(tween(SPLASH_FADE_OUT_MS)),
        modifier = modifier,
    ) {
        val current = state
        if (current != null) {
            // Re-derived against the live gate on every recomposition (the
            // collected snapshot above is the recomposition trigger); an
            // unresolvable title gets the neutral surface too.
            val content = current.manga?.let { manga ->
                gateSnapshot.let { gate.splashContent(manga) }
            } ?: CoverSplashContent.NEUTRAL
            BookCoverSplash(
                cover = if (content == CoverSplashContent.COVER) {
                    current.manga?.asMangaCover()
                } else {
                    null
                },
                content = content,
            )
        }
    }
}

/**
 * Reader-side cover splash: shown over the reader while it prepares
 * ([chaptersReady] is false), cross-fading out once the first chapters
 * land, with a hard cap so a failed load never leaves it stuck. The gate
 * runs before the cover is composed, exactly as in [CoverSplashHost];
 * a still-loading (null) manga shows the neutral surface.
 */
@Composable
fun ReaderCoverSplash(
    manga: Manga?,
    chaptersReady: Boolean,
    gate: FamilyModeGate,
    coverAllowed: Boolean,
    modifier: Modifier = Modifier,
) {
    // Saveable, not plain remember: an activity recreation (e.g. a night
    // mode change — ReaderActivity does not handle uiMode) must not bring
    // the splash back over the loaded reader. A new reader session starts
    // with no saved state, so its splash still shows.
    var dismissed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(SPLASH_READER_HARD_CAP_MS)
        dismissed = true
    }
    LaunchedEffect(chaptersReady) {
        if (chaptersReady) {
            delay(SPLASH_FADE_DELAY_MS)
            dismissed = true
        }
    }

    // Gate check first, and live: collecting the snapshot recomposes this
    // splash when the Family Mode policy changes, so a title denied
    // mid-splash drops its cover instead of riding out the timer. The
    // session-copy check is ANDed with [coverAllowed], the reader's live
    // authorization against the CURRENT stored title — a background
    // metadata refresh that blocks the title after admission hides the
    // cover too. The cover model is only built for a cleared title.
    val gateSnapshot by gate.snapshot.collectAsState()
    val content = if (coverAllowed) {
        manga?.let { manga ->
            gateSnapshot.let { gate.splashContent(manga) }
        } ?: CoverSplashContent.NEUTRAL
    } else {
        CoverSplashContent.NEUTRAL
    }
    val cover = if (content == CoverSplashContent.COVER) manga?.asMangaCover() else null

    AnimatedVisibility(
        visible = !dismissed,
        enter = fadeIn(tween(SPLASH_FADE_IN_MS)),
        exit = fadeOut(tween(SPLASH_FADE_OUT_MS)),
        // The splash obscures the reader, so it owns the input while it
        // is on screen (including the fade-out): a tap must not reach the
        // pager and turn a page underneath it. Input restores itself when
        // the splash leaves composition.
        modifier = modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent().changes.forEach { it.consume() }
                }
            }
        },
    ) {
        BookCoverSplash(cover = cover, content = content)
    }
}

private const val SPLASH_COVER_HEIGHT_FRACTION = 0.72f

/** How long the navigation-layer splash stays up before cross-fading. */
private const val SPLASH_DURATION_MS = 600L

/** Absolute cap for the reader splash, so an error state is never covered. */
private const val SPLASH_READER_HARD_CAP_MS = 3000L

private const val SPLASH_FADE_DELAY_MS = 200L
private const val SPLASH_FADE_IN_MS = 150
private const val SPLASH_FADE_OUT_MS = 250
