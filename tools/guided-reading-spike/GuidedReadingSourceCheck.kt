package ca.mpreg.webgpuviewer.viewer

import kotlin.math.abs
import ca.mpreg.webgpuviewer.viewer.GuidedReadingSource as S

fun main() {
    var count = 0
    fun test(name: String, f: () -> Boolean) { check(f()) { name }; count++; println("PASS: $name") }
    val rect = intArrayOf(25, 50, 75, 150)
    val region = checkNotNull(S.region(rect, 100, 200))
    fun near(actual: FloatArray?, expected: FloatArray): Boolean = actual != null &&
        actual.size == expected.size && actual.indices.all { abs(actual[it] - expected[it]) < 1e-5f }
    test("normalized source bounds") { region.bounds == GuidedReadingPlan.Bounds(.25f, .25f, .75f, .75f) }
    test("stable per-image geometry ID") { S.region(rect.copyOf(), 100, 200)?.id == region.id }
    test("different panel geometry has distinct ID") { S.region(intArrayOf(0, 0, 25, 50), 100, 200)?.id != region.id }
    test("invalid map dimensions") { S.region(rect, 0, 200) == null }
    test("out-of-map or empty rectangle rejected") { S.region(intArrayOf(25, 50, 101, 150), 100, 200) == null && S.region(intArrayOf(25, 50, 25, 150), 100, 200) == null }
    test("portrait letterbox projection") { near(S.project(region.bounds, floatArrayOf(.1f, 0f, .9f, 1f)), floatArrayOf(.3f, .25f, .7f, .75f)) }
    test("spread constituent and anisotropic projection") { near(S.project(region.bounds, floatArrayOf(.55f, -.2f, 1.05f, 1.4f)), floatArrayOf(.675f, .2f, .925f, 1f)) }
    test("invalid viewport placement") { S.project(region.bounds, floatArrayOf(0f, 0f, Float.NaN, 1f)) == null && S.project(region.bounds, floatArrayOf(1f, 0f, 0f, 1f)) == null }
    test("next and previous") { S.step(1, 3, true) == 2 && S.step(1, 3, false) == 0 }
    test("clamp ends and reject empty") { S.step(0, 3, false) == 0 && S.step(2, 3, true) == 2 && S.step(0, 0, true) == null }
    println("$count source checks passed")
}
