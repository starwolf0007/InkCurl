package ca.mpreg.webgpuviewer.viewer

import ca.mpreg.webgpuviewer.viewer.GuidedReadingPlan as G

fun main() {
    fun r(id: String, l: Float, t: Float, rr: Float, b: Float, confidence: Float = 1f) =
        G.Region(id, G.Bounds(l, t, rr, b), confidence)
    val top = r("top", 0f, 0f, 1f, .45f)
    val bottom = r("bottom", 0f, .55f, 1f, 1f)
    val left = r("left", .1f, .1f, .3f, .2f)
    val right = r("right", .6f, .11f, .8f, .21f)
    val later = r("later", .2f, .3f, .4f, .4f)
    val panels = listOf(top, bottom)
    val balloons = listOf(later, right, left)
    fun plan(p: List<G.Region> = panels, b: List<G.Region> = balloons, m: G.Mode = G.Mode.DIALOGUE,
             d: G.Direction = G.Direction.LTR) = G.build(p, b, m, d)
    var count = 0
    fun test(name: String, f: () -> Boolean) { check(f()) { name }; count++; println("PASS: $name") }
    test("LTR rows and wordless panel") { plan().stops.map { it.id } == listOf("dialogue:left", "dialogue:right", "dialogue:later", "panel:bottom") }
    test("RTL rows") { plan(d = G.Direction.RTL).stops.map { it.id } == listOf("dialogue:right", "dialogue:left", "dialogue:later", "panel:bottom") }
    test("panel mode preserves supplied order") { plan(p = panels.reversed(), m = G.Mode.PANEL).stops.map { it.id } == listOf("panel:bottom", "panel:top") }
    test("no balloons preserves panels") { plan(b = emptyList()).stops.all { it.kind == G.Kind.PANEL } }
    test("empty panels falls back") { plan(p = emptyList()).needsReview }
    test("outside panel falls back") { plan(b = listOf(r("gap", .1f, .46f, .2f, .54f))).stops.single().kind == G.Kind.PAGE }
    test("ambiguous ownership falls back") { plan(p = listOf(top, top.copy(id = "overlap")), b = listOf(left)).needsReview }
    test("low confidence falls back") { plan(b = listOf(left.copy(confidence = .1f))).needsReview }
    test("invalid coordinates fall back") { plan(b = listOf(left.copy(bounds = G.Bounds(Float.NaN, 0f, .2f, .2f)))).needsReview }
    test("duplicate region IDs fall back") { plan(b = listOf(left, left)).needsReview }
    test("stable result on detector input permutation") { plan().stops == plan(b = balloons.reversed()).stops }
    test("bubble confidence does not block panel mode") { !plan(b = listOf(left.copy(confidence = 0f)), m = G.Mode.PANEL).needsReview }
    println("$count checks passed")
}
