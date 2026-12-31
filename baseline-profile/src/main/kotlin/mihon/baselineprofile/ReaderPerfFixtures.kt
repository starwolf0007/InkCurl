package mihon.baselineprofile

/**
 * Synthetic titles produced by `tools/reader-perf/generate_fixtures.py`.
 *
 * These names are generated labels, not published manga or comic titles.
 * Benchmarks look for them in Local source after the operator seeds the
 * device; they never ship inside the app APK.
 */
internal object ReaderPerfFixtures {
    const val PAGED_TITLE = "InkCurlPerf Paged Sample"
    const val WEBTOON_TITLE = "InkCurlPerf Webtoon Sample"
    const val CHAPTER_NAME = "Chapter 01"
    const val PAGED_PAGE_COUNT = 24
    const val WEBTOON_PAGE_COUNT = 12
}
