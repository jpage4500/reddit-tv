package com.jpage4500.reddittv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.jpage4500.reddittv.manager.openLink
import com.jpage4500.reddittv.ui.theme.Colors
import com.jpage4500.reddittv.util.*

/**
 * a post's text or a comment's body — reddit markdown — shown the way reddit does: paragraphs,
 * headings, lists, quotes, code, tables, and bold / italic / links / spoilers in the text. a tap
 * opens a link, or shows a spoiler
 */
@Composable
fun RedditText(
    text: String,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(text) { RedditMarkdown.parse(text) }
    val style = MdStyle(fontSize, lineHeight.value / fontSize.value, color)
    MdBlocks(blocks, style, modifier)
}

private data class MdStyle(val fontSize: TextUnit, val lineHeightRatio: Float, val color: Color) {
    val lineHeight get() = fontSize * lineHeightRatio
}

@Composable
private fun MdBlocks(blocks: List<MdBlock>, style: MdStyle, modifier: Modifier = Modifier) {
    // the gap between blocks follows the text size
    val gap = with(LocalDensity.current) { (style.fontSize * 0.6f).toDp() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        for (block in blocks) MdBlockView(block, style)
    }
}

@Composable
private fun MdBlockView(block: MdBlock, style: MdStyle) {
    when (block) {
        is MdBlock.Paragraph -> MdText(block.text, style)
        is MdBlock.Heading -> {
            val scale = when (block.level) {
                1 -> 1.4f
                2 -> 1.25f
                3 -> 1.15f
                else -> 1.05f
            }
            MdText(block.text, style.copy(fontSize = style.fontSize * scale, lineHeightRatio = 1.3f), fontWeight = FontWeight.Bold)
        }
        is MdBlock.MdList -> MdListView(block, style)
        is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Colors.QuoteBar))
            Spacer(Modifier.width(10.dp))
            MdBlocks(block.blocks, style.copy(color = Colors.TextDim), Modifier.weight(1f))
        }
        is MdBlock.Code -> Text(
            text = block.text,
            fontSize = style.fontSize * 0.9f,
            lineHeight = style.fontSize * 0.9f * 1.4f,
            fontFamily = FontFamily.Monospace,
            color = style.color,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(Colors.CodeBackground)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
        MdBlock.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.TableBorder))
        is MdBlock.Table -> MdTableView(block, style)
    }
}

@Composable
private fun MdListView(list: MdBlock.MdList, style: MdStyle) {
    val density = LocalDensity.current
    val indent = with(density) { (style.fontSize * 1.2f).toDp() }
    // wide enough for "10." so the items' text lines up
    val markerWidth = with(density) { (style.fontSize * (if (list.items.any { it.marker.length > 2 }) 1.9f else 1.3f)).toDp() }
    val itemGap = with(density) { (style.fontSize * 0.3f).toDp() }
    Column(verticalArrangement = Arrangement.spacedBy(itemGap)) {
        for (item in list.items) {
            Row(Modifier.padding(start = indent * (item.depth + 0.4f))) {
                Text(
                    text = item.marker,
                    fontSize = style.fontSize,
                    lineHeight = style.lineHeight,
                    color = style.color,
                    modifier = Modifier.width(markerWidth),
                )
                MdText(item.text, style, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MdTableView(table: MdBlock.Table, style: MdStyle) {
    val cellStyle = style.copy(fontSize = style.fontSize * 0.9f, lineHeightRatio = 1.35f)
    val shape = RoundedCornerShape(6.dp)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, Colors.TableBorder, shape)) {
        MdTableRow(table.header, table.aligns, cellStyle, FontWeight.Bold, Modifier.background(Colors.CodeBackground))
        for (row in table.rows) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.TableBorder))
            MdTableRow(row, table.aligns, cellStyle)
        }
    }
}

@Composable
private fun MdTableRow(cells: List<String>, aligns: List<TextAlign>, style: MdStyle, fontWeight: FontWeight? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        cells.forEachIndexed { index, cell ->
            if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Colors.TableBorder))
            MdText(
                text = cell,
                style = style,
                fontWeight = fontWeight,
                textAlign = aligns[index],
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/** one block's inline markdown; it keeps which of its spoilers have been tapped open */
@Composable
private fun MdText(
    text: String,
    style: MdStyle,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
) {
    var revealed by remember(text) { mutableStateOf(emptySet<Int>()) }
    val annotated = remember(text, revealed) {
        MarkdownInline(revealed = revealed, onReveal = { revealed = revealed + it }, onLink = ::openLink).build(text)
    }
    Text(
        text = annotated,
        fontSize = style.fontSize,
        lineHeight = style.lineHeight,
        color = style.color,
        fontWeight = fontWeight,
        textAlign = textAlign,
        modifier = modifier,
    )
}
