package com.canonreader.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canonreader.app.ui.theme.CanonGilt
import com.canonreader.app.ui.theme.Garamond

/**
 * A post's text in pieces the screen can lay out as they scroll into view. Most posts are one
 * piece; a chapter that runs for hours is many, cut between paragraphs, with nothing to show for it.
 */
class Passage(val pieces: List<List<HtmlBlock>>) {
    private val starts = pieces.runningFold(0) { sum, piece -> sum + piece.sumOf { it.length } }

    /** How far into the whole text [fraction] of the way through [piece] is, 0 to 1. */
    fun place(piece: Int, fraction: Float): Float =
        ((starts[piece] + fraction.toDouble() * (starts[piece + 1] - starts[piece])) / starts.last().coerceAtLeast(1)).toFloat()

    /** The piece [place] falls in, and how far through it. */
    fun find(place: Float): Pair<Int, Float> {
        val at = place.toDouble() * starts.last()
        val piece = (starts.indexOfLast { it <= at }).coerceIn(pieces.indices)
        return piece to ((at - starts[piece]) / (starts[piece + 1] - starts[piece]).coerceAtLeast(1)).toFloat()
    }

    companion object {
        /** Parses a post's HTML. Slow for the longest chapters, so not for the main thread. */
        fun of(html: String): Passage {
            val blocks = parseHtmlBlocks(html)
            if (blocks.sumOf { it.length } <= WHOLE_UP_TO) return Passage(listOf(blocks))
            val pieces = mutableListOf(mutableListOf<HtmlBlock>())
            var length = 0
            for (block in blocks) {
                if (length >= PIECE) {
                    pieces += mutableListOf<HtmlBlock>()
                    length = 0
                }
                pieces.last() += block
                length += block.length
            }
            return Passage(pieces)
        }

        // Characters. The longest parts of the earlier releases stay whole.
        private const val WHOLE_UP_TO = 45_000
        private const val PIECE = 6_000
    }
}

private val HtmlBlock.length: Int
    get() = when (this) {
        is HtmlBlock.Paragraph -> text.length
        is HtmlBlock.Heading -> text.length
        is HtmlBlock.Quote -> blocks.sumOf { it.length }
        is HtmlBlock.ListBlock -> items.sumOf { it.length }
        HtmlBlock.Rule -> 0
    }

/** Renders post HTML as native Compose text in the blog's reading type. */
@Composable
fun HtmlContent(
    html: String,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily = Garamond,
    fontSize: TextUnit = 19.sp,
    lineHeight: TextUnit = 30.sp,
    selectable: Boolean = false,
) {
    HtmlContent(remember(html) { parseHtmlBlocks(html) }, modifier, fontFamily, fontSize, lineHeight, selectable)
}

@Composable
fun HtmlContent(
    blocks: List<HtmlBlock>,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily = Garamond,
    fontSize: TextUnit = 19.sp,
    lineHeight: TextUnit = 30.sp,
    selectable: Boolean = false,
) {
    val bodyStyle = TextStyle(
        fontFamily = fontFamily,
        fontSize = fontSize,
        lineHeight = lineHeight,
        color = MaterialTheme.colorScheme.onSurface,
    )
    val content: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            blocks.forEach { block -> RenderBlock(block, bodyStyle) }
        }
    }
    if (selectable) {
        SelectableSurface(modifier = modifier) { content() }
    } else {
        Box(modifier = modifier) { content() }
    }
}

@Composable
private fun RenderBlock(block: HtmlBlock, bodyStyle: TextStyle) {
    when (block) {
        is HtmlBlock.Paragraph -> Text(text = block.text, style = bodyStyle)
        is HtmlBlock.Heading -> Text(
            text = block.text,
            style = bodyStyle.copy(
                fontFamily = Garamond,
                fontWeight = FontWeight.SemiBold,
                fontSize = when (block.level) {
                    1 -> 27.sp
                    2 -> 25.sp
                    3 -> 22.sp
                    4 -> 20.sp
                    else -> 19.sp
                },
                lineHeight = 30.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
        is HtmlBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(CanonGilt)
            )
            Column(
                Modifier.padding(start = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                block.blocks.forEach { RenderBlock(it, bodyStyle) }
            }
        }
        is HtmlBlock.ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            block.items.forEachIndexed { index, item ->
                Row {
                    Text(
                        text = if (block.ordered) "${index + 1}." else "•",
                        style = bodyStyle,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                    Text(text = item, style = bodyStyle)
                }
            }
        }
        HtmlBlock.Rule -> HorizontalDivider()
    }
}
