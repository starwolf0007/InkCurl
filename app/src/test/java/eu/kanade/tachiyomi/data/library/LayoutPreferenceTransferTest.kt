package eu.kanade.tachiyomi.data.library

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.sync.SyncFileCodec
import eu.kanade.tachiyomi.data.sync.SyncFileData
import eu.kanade.tachiyomi.ui.library.libraryPosture
import io.kotest.matchers.shouldBe
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Test
import tachiyomi.presentation.core.components.adaptive.InkCurlWindowState

class LayoutPreferenceTransferTest {

    @Test
    fun `landscape tablet has its own bucket while fold and phone buckets stay distinct`() {
        posture(960, 640) shouldBe LibraryPosture.TabletLandscape
        posture(640, 960) shouldBe LibraryPosture.TabletPortrait
        posture(740, 824) shouldBe LibraryPosture.InnerSquare
        posture(360, 840) shouldBe LibraryPosture.CoverNarrow
        posture(840, 390) shouldBe LibraryPosture.StandardPhone
    }

    @Test
    fun `portable categories map to destination ids and reserve the default key`() {
        val source = json(
            """{"version":1,"categories":{"default":{"sort":"default sort"},"5":{"sort":"named sort"},"7":{"sort":"missing"}},"profiles":{}}""",
        )
        val portable = LayoutPreferenceTransfer.export(source, mapOf("5" to "default", "7" to "Other"), true)
        val target = json("""{"version":1,"categories":{"5":{"sort":"unrelated"}},"profiles":{}}""")
        val restored = LayoutPreferenceTransfer.import(target, portable, mapOf("23" to "default"), true)
        restored shouldBe json(
            """{"version":1,"categories":{"default":{"sort":"default sort"},"23":{"sort":"named sort"},"5":{"sort":"unrelated"}},"profiles":{}}""",
        )
        LayoutPreferenceTransfer.import(target, portable, mapOf("23" to "default"), false) shouldBe target
    }

    @Test
    fun `each key keeps its most recent settings and both sides keep unknown fields`() {
        val local = json(
            """{"version":1,"categories":{"default":{"updatedAt":20,"filters":{"unread":"INCLUDE","nextFlag":true}}},"profiles":{"TabletLandscape":{"updatedAt":5,"columns":3,"future":{}}},"localExtra":true}""",
        )
        val remote = json(
            """{"version":1,"categories":{"default":{"updatedAt":10,"filters":{"unread":"EXCLUDE","nextOtherFlag":true}}},"profiles":{"TabletLandscape":{"updatedAt":15,"columns":6},"TabletPortrait":{"columns":4}},"remoteExtra":true}""",
        )
        val merged = LayoutPreferenceTransfer.merge(local, remote)
        merged shouldBe json(
            """{"version":1,"categories":{"default":{"updatedAt":20,"filters":{"unread":"INCLUDE","nextFlag":true,"nextOtherFlag":true}}},"profiles":{"TabletLandscape":{"updatedAt":15,"columns":6,"future":{}},"TabletPortrait":{"columns":4}},"localExtra":true,"remoteExtra":true}""",
        )
        LayoutPreferenceTransfer.merge(remote, local) shouldBe merged
        LayoutPreferenceTransfer.merge(merged, remote) shouldBe merged
    }

    @Test
    fun `an edit after a sync snapshot survives reconciliation and clocks advance on repeat edits`() {
        val before = json("""{"updatedAt":10,"columns":2}""")
        val edited = LayoutPreferenceTransfer.stamp(before, json("""{"columns":4}"""), 15)
        val repeated = LayoutPreferenceTransfer.stamp(edited, json("""{"columns":5}"""), 15)
        repeated["updatedAt"] shouldBe JsonPrimitive(16)
        val snapshot = json("""{"version":1,"categories":{},"profiles":{"StandardPhone":$before}}""")
        val current = json("""{"version":1,"categories":{},"profiles":{"StandardPhone":$repeated}}""")
        LayoutPreferenceTransfer.import(current, snapshot, emptyMap(), true) shouldBe current
    }

    @Test
    fun `equal timestamps converge across repeated syncs`() {
        val first = json("""{"version":1,"categories":{},"profiles":{"StandardPhone":{"updatedAt":7,"columns":2}}}""")
        val second = json("""{"version":1,"categories":{},"profiles":{"StandardPhone":{"updatedAt":7,"columns":4}}}""")
        val merged = LayoutPreferenceTransfer.merge(first, second)
        LayoutPreferenceTransfer.merge(second, first) shouldBe merged
        LayoutPreferenceTransfer.merge(first, merged) shouldBe merged
        LayoutPreferenceTransfer.merge(merged, second) shouldBe merged
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun `layout is optional in sync files and backups and round trips when present`() {
        val layout = json("""{"version":1,"categories":{},"profiles":{},"future":true}""")
        val key = LayoutPreferenceTransfer.BLOCK
        val legacy = SyncFileCodec.decode("""{"version":1,"chapters":[]}""") as SyncFileCodec.ParseResult.Ok
        legacy.data.unknownFields[key] shouldBe null
        val sync = SyncFileData(unknownFields = mapOf(key to layout))
        SyncFileCodec.decode(SyncFileCodec.encode(sync)) shouldBe SyncFileCodec.ParseResult.Ok(sync)

        val oldBackup = Backup(emptyList())
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), oldBackup)
        ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes).layoutPreferences shouldBe null
        val updated = oldBackup.copy(layoutPreferences = layout.toString())
        val updatedBytes = ProtoBuf.encodeToByteArray(Backup.serializer(), updated)
        ProtoBuf.decodeFromByteArray(Backup.serializer(), updatedBytes) shouldBe updated
    }

    private fun posture(width: Int, height: Int): LibraryPosture =
        InkCurlWindowState.resolve(DpSize(width.dp, height.dp)).libraryPosture()

    private fun json(input: String): JsonObject = Json.parseToJsonElement(input) as JsonObject
}
