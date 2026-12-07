package eu.kanade.presentation.manga.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.paperEdgeColor
import eu.kanade.presentation.theme.paperEdgeDeepColor

enum class BookPresentationFormat {
    /** Manga tankobon and graphic novels: double opaque paper-edge slabs + subtle spine crease. */
    BOOK,

    /** Western floppy comics: sleek crisp corners + single thin opaque paper edge, no deep spine groove. */
    COMIC_FLOPPY,

    /** Magazines: rendered completely flat on every surface with a clean hairline edge. */
    MAGAZINE,
}

private val BookCoverShape = RoundedCornerShape(10.dp)
private val ComicCoverShape = RoundedCornerShape(6.dp)

/**
 * Physical book presentation wrapper around [MangaCoverNatural].
 *
 * Preserves the cover's true aspect ratio with zero overlay chrome on the artwork.
 * Books receive opaque paper-slab page edges behind the trailing edge and a subtle
 * left spine crease; floppy comics receive a thinner single paper edge; magazines
 * stay completely flat on every surface.
 */
@Composable
fun PhysicalBookCover(
    data: Any?,
    aspectRatio: Float,
    format: BookPresentationFormat,
    modifier: Modifier = Modifier,
    contentDescription: String = "",
    onAspectLearned: ((Float) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    if (format == BookPresentationFormat.MAGAZINE) {
        val hairline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        Box(
            modifier = modifier
                .shadow(elevation = 2.dp, shape = BookCoverShape)
                .border(width = 0.75.dp, color = hairline, shape = BookCoverShape),
        ) {
            MangaCoverNatural(
                data = data,
                aspectRatio = aspectRatio,
                contentDescription = contentDescription,
                shape = BookCoverShape,
                onAspectLearned = onAspectLearned,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        return
    }

    val slabPrimary = MaterialTheme.paperEdgeColor
    val slabSecondary = MaterialTheme.paperEdgeDeepColor
    val edgeOutline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    if (format == BookPresentationFormat.COMIC_FLOPPY) {
        Box(modifier = modifier) {
            // Single slim opaque paper edge for floppy comic issues
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(start = 2.5.dp, top = 2.dp, bottom = 0.5.dp)
                    .background(slabPrimary, ComicCoverShape)
                    .border(0.5.dp, edgeOutline, ComicCoverShape),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 2.5.dp, bottom = 1.5.dp)
                    .shadow(elevation = 3.dp, shape = ComicCoverShape),
            ) {
                MangaCoverNatural(
                    data = data,
                    aspectRatio = aspectRatio,
                    contentDescription = contentDescription,
                    shape = ComicCoverShape,
                    onAspectLearned = onAspectLearned,
                    onClick = onClick,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        return
    }

    Box(modifier = modifier) {
        // Back opaque paper-edge slab (never translucent ghost art)
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(start = 6.dp, top = 5.dp, bottom = 2.dp)
                .background(slabSecondary, BookCoverShape)
                .border(0.5.dp, edgeOutline, BookCoverShape),
        )
        // Mid opaque paper-edge slab
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(start = 3.dp, top = 2.5.dp, end = 2.5.dp, bottom = 1.dp)
                .background(slabPrimary, BookCoverShape)
                .border(0.5.dp, edgeOutline, BookCoverShape),
        )
        // Front cover art with subtle physical spine crease
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 5.dp, bottom = 3.dp)
                .shadow(elevation = 4.dp, shape = BookCoverShape),
        ) {
            MangaCoverNatural(
                data = data,
                aspectRatio = aspectRatio,
                contentDescription = contentDescription,
                shape = BookCoverShape,
                onAspectLearned = onAspectLearned,
                onClick = onClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .drawWithContent {
                        drawContent()
                        // Subtle left spine crease (1dp shadow + 1dp soft highlight)
                        val creaseX = 6.dp.toPx()
                        val stroke = 1.dp.toPx()
                        drawRect(
                            color = Color.Black.copy(alpha = 0.14f),
                            topLeft = Offset(creaseX, 0f),
                            size = Size(stroke, size.height),
                        )
                        drawRect(
                            color = Color.White.copy(alpha = 0.16f),
                            topLeft = Offset(creaseX + stroke, 0f),
                            size = Size(stroke, size.height),
                        )
                    },
            )
        }
    }
}
