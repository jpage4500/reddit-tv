package com.jpage4500.reddittv.util

import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.em
import com.jpage4500.reddittv.ui.theme.Colors

/** one block of a post's text or a comment's body: what [RedditMarkdown.parse] turns markdown into */
sealed interface MdBlock {
    /** inline markdown; a "\n" in it is a line break */
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class MdList(val items: List<MdListItem>) : MdBlock
    data class Quote(val blocks: List<MdBlock>) : MdBlock
    data class Code(val text: String) : MdBlock
    data object Rule : MdBlock
    data class Table(val header: List<String>, val aligns: List<TextAlign>, val rows: List<List<String>>) : MdBlock
}

/** a list item: [depth] 0 is the outer list; [marker] is "•" or "3." */
data class MdListItem(val depth: Int, val marker: String, val text: String)

/**
 * reddit's markdown, parsed well enough to show it the way reddit does: paragraphs (one newline is
 * a space, as on reddit), headings, bullet and numbered lists (nested), quotes, code, tables and
 * rules — and inline **bold**, *italic*, ~~strike~~, `code`, ^superscript, >!spoilers!<, links and
 * bare r/ and u/ names
 */
object RedditMarkdown {
    private val FENCE = Regex("""^\s{0,3}(```|~~~).*$""")
    private val HEADING = Regex("""^\s{0,3}(#{1,6})\s*(.*?)\s*#*\s*$""")
    private val RULE = Regex("""^\s{0,3}([-*_])(\s*\1){2,}\s*$""")
    private val SETEXT = Regex("""^\s{0,3}(=+|-+)\s*$""")
    private val LIST_ITEM = Regex("""^(\s*)([-*+]|\d{1,9}[.)])(?:\s+(.*)|$)""")
    private val TABLE_SEP = Regex("""^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$""")
    private val BULLETS = listOf("•", "◦", "▪")

    fun parse(text: String): List<MdBlock> = parseBlocks(text.replace("\r\n", "\n").replace("\t", "    ").split('\n'))

    /** [text] with its markdown taken out, for a preview; a spoiler shows as blocks */
    fun plainText(text: String): String {
        val inline = MarkdownInline(plain = true)
        val sb = StringBuilder()
        fun add(s: String) {
            if (s.isBlank()) return
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(s)
        }
        fun walk(blocks: List<MdBlock>) {
            for (block in blocks) when (block) {
                is MdBlock.Paragraph -> add(inline.build(block.text).text)
                is MdBlock.Heading -> add(inline.build(block.text).text)
                is MdBlock.MdList -> block.items.forEach { add(inline.build(it.text).text) }
                is MdBlock.Quote -> walk(block.blocks)
                is MdBlock.Code -> add(block.text)
                is MdBlock.Table -> (listOf(block.header) + block.rows).forEach { row -> row.forEach { add(inline.build(it).text) } }
                MdBlock.Rule -> {}
            }
        }
        walk(parse(text))
        return sb.toString()
    }

    private fun parseBlocks(lines: List<String>): List<MdBlock> {
        val blocks = mutableListOf<MdBlock>()
        val para = mutableListOf<String>()
        fun flush() {
            if (para.isNotEmpty()) {
                blocks += MdBlock.Paragraph(joinLines(para))
                para.clear()
            }
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                isBlank(line) -> {
                    flush()
                    i++
                }
                FENCE.matches(line) -> {
                    flush()
                    val fence = line.trim().take(3)
                    val code = mutableListOf<String>()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith(fence)) code += lines[i++]
                    i++ // the closing fence
                    blocks += MdBlock.Code(code.joinToString("\n").trimEnd())
                }
                para.isEmpty() && indentOf(line) >= 4 -> {
                    val code = mutableListOf<String>()
                    while (i < lines.size && (isBlank(lines[i]) || indentOf(lines[i]) >= 4)) code += lines[i++].drop(4)
                    blocks += MdBlock.Code(code.joinToString("\n").trimEnd())
                }
                // "Title\n===" / "Title\n---"
                para.isNotEmpty() && SETEXT.matches(line) -> {
                    val level = if (line.trim().startsWith("=")) 1 else 2
                    blocks += MdBlock.Heading(level, joinLines(para))
                    para.clear()
                    i++
                }
                RULE.matches(line) -> {
                    flush()
                    blocks += MdBlock.Rule
                    i++
                }
                HEADING.matches(line) -> {
                    flush()
                    val m = HEADING.matchEntire(line)!!
                    blocks += MdBlock.Heading(m.groupValues[1].length, m.groupValues[2])
                    i++
                }
                isQuote(line) -> {
                    flush()
                    val quoted = mutableListOf<String>()
                    // a line without ">" right after a quoted one carries on its paragraph
                    while (i < lines.size && (isQuote(lines[i]) || (!isBlank(lines[i]) && quoted.isNotEmpty() &&
                            !isBlank(quoted.last()) && !startsBlock(lines[i])))
                    ) {
                        val l = lines[i++]
                        quoted += if (isQuote(l)) l.trimStart().removePrefix(">").removePrefix(" ") else l
                    }
                    blocks += MdBlock.Quote(parseBlocks(quoted))
                }
                LIST_ITEM.matches(line) -> {
                    flush()
                    i = parseList(lines, i, blocks)
                }
                line.contains('|') && i + 1 < lines.size && TABLE_SEP.matches(lines[i + 1]) && lines[i + 1].contains('-') -> {
                    flush()
                    val header = tableCells(line)
                    val aligns = tableCells(lines[i + 1]).map {
                        when {
                            it.startsWith(":") && it.endsWith(":") -> TextAlign.Center
                            it.endsWith(":") -> TextAlign.End
                            else -> TextAlign.Start
                        }
                    }
                    i += 2
                    val rows = mutableListOf<List<String>>()
                    while (i < lines.size && !isBlank(lines[i]) && lines[i].contains('|')) rows += tableCells(lines[i++])
                    // every row as wide as the header
                    val width = header.size
                    blocks += MdBlock.Table(
                        header = header,
                        aligns = List(width) { aligns.getOrElse(it) { TextAlign.Start } },
                        rows = rows.map { row -> List(width) { row.getOrElse(it) { "" } } },
                    )
                }
                else -> {
                    para += line
                    i++
                }
            }
        }
        flush()
        return blocks
    }

    /** the list starting at [start] added to [blocks]; returns the line after it */
    private fun parseList(lines: List<String>, start: Int, blocks: MutableList<MdBlock>): Int {
        val items = mutableListOf<MdListItem>()
        // the indent of each open level, and its last number (null: a bullet list)
        val indents = mutableListOf<Int>()
        val numbers = mutableListOf<Int?>()
        var depth = 0
        var marker = ""
        val text = StringBuilder()
        var hasItem = false
        var blankBefore = false
        fun finishItem() {
            if (hasItem) items += MdListItem(depth, marker, text.toString().trim())
            text.clear()
            hasItem = false
        }
        var i = start
        while (i < lines.size) {
            val line = lines[i]
            if (isBlank(line)) {
                blankBefore = true
                i++
                continue
            }
            val m = LIST_ITEM.matchEntire(line)
            if (m != null && !RULE.matches(line)) {
                // a list ends at a blank line followed by something unindented that isn't an item
                finishItem()
                val indent = m.groupValues[1].length
                while (indents.isNotEmpty() && indent < indents.last()) {
                    indents.removeAt(indents.lastIndex)
                    numbers.removeAt(numbers.lastIndex)
                }
                if (indents.isEmpty() || indent >= indents.last() + 2) {
                    indents += indent
                    numbers += null
                }
                depth = indents.lastIndex
                val token = m.groupValues[2]
                marker = if (token[0].isDigit()) {
                    val n = numbers[depth]?.plus(1) ?: token.dropLast(1).toIntOrNull() ?: 1
                    numbers[depth] = n
                    "$n."
                } else {
                    numbers[depth] = null
                    BULLETS[depth.coerceAtMost(BULLETS.lastIndex)]
                }
                appendLine(text, m.groupValues[3])
                hasItem = true
            } else if (blankBefore && indentOf(line) < 2) {
                break
            } else if (!blankBefore && indentOf(line) < 2 && startsBlock(line)) {
                break
            } else {
                // more of the item: after a blank line, a new paragraph in it
                if (blankBefore) text.append('\n')
                appendLine(text, line.trim())
            }
            blankBefore = false
            i++
        }
        finishItem()
        blocks += MdBlock.MdList(items)
        return i
    }

    /** a paragraph's lines joined the way reddit does: a space, or a break after "  " or "\" */
    private fun joinLines(lines: List<String>): String {
        val sb = StringBuilder()
        lines.forEach { appendLine(sb, it) }
        return sb.toString().trim()
    }

    private fun appendLine(sb: StringBuilder, line: String) {
        if (sb.isNotEmpty() && sb.last() != '\n') sb.append(' ')
        val hardBreak = line.endsWith("  ") || (line.endsWith("\\") && !line.endsWith("\\\\"))
        sb.append(line.trim().removeSuffix("\\").trimEnd())
        if (hardBreak) sb.append('\n')
    }

    private fun tableCells(line: String): List<String> {
        var s = line.trim()
        if (s.startsWith("|")) s = s.substring(1)
        if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
        return s.split(Regex("""(?<!\\)\|""")).map { it.trim().replace("\\|", "|") }
    }

    /** a line that starts a block of its own, so it doesn't carry on a paragraph */
    private fun startsBlock(line: String): Boolean =
        FENCE.matches(line) || RULE.matches(line) || HEADING.matches(line) || isQuote(line) || LIST_ITEM.matches(line)

    // ">!" starts a spoiler, not a quote
    private fun isQuote(line: String): Boolean {
        val t = line.trimStart()
        return indentOf(line) < 4 && t.startsWith(">") && !t.startsWith(">!")
    }

    private fun indentOf(line: String): Int = line.length - line.trimStart(' ').length

    /** blank — also a line of just "&#x200B;" or "&nbsp;", which people use for an empty line */
    private fun isBlank(line: String): Boolean =
        Utils.decodeHtmlEntities(line).all { it.isWhitespace() || it == '​' || it == ' ' }
}

/**
 * inline markdown made an [AnnotatedString]. [plain] leaves out every style and link (a preview);
 * otherwise a link calls [onLink], and a spoiler stays hidden until tapped — [revealed] are the ones
 * tapped so far, by "n" for the n-th spoiler in the text
 */
class MarkdownInline(
    private val plain: Boolean = false,
    private val revealed: Set<Int> = emptySet(),
    private val onReveal: (Int) -> Unit = {},
    private val onLink: (String) -> Unit = {},
) {
    private var spoilers = 0

    fun build(text: String): AnnotatedString {
        spoilers = 0
        return buildAnnotatedString { appendInline(Utils.decodeHtmlEntities(text)) }
    }

    private fun AnnotatedString.Builder.styled(style: SpanStyle, block: AnnotatedString.Builder.() -> Unit) {
        if (plain) block() else withStyle(style) { block() }
    }

    private fun AnnotatedString.Builder.appendInline(s: String) {
        val run = StringBuilder()
        fun flush() {
            if (run.isNotEmpty()) {
                append(run.toString())
                run.clear()
            }
        }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] in ESCAPABLE) {
                run.append(s[i + 1])
                i += 2
                continue
            }
            val next = when (c) {
                '`' -> code(s, i, ::flush)
                '>' -> if (s.startsWith(">!", i)) spoiler(s, i, ::flush) else -1
                '*', '_' -> emphasis(s, i, c, ::flush)
                '~' -> if (s.startsWith("~~", i)) wrapped(s, i, "~~", STRIKE, ::flush) else -1
                '^' -> superscript(s, i, ::flush)
                '[' -> markdownLink(s, i, ::flush)
                'h' -> bareLink(s, i, ::flush)
                'r', 'u', '/' -> redditName(s, i, ::flush)
                else -> -1
            }
            if (next > i) {
                i = next
            } else {
                run.append(c)
                i++
            }
        }
        flush()
    }

    // each returns the index after what it read, or -1 when [i] doesn't start one

    private fun AnnotatedString.Builder.code(s: String, i: Int, flush: () -> Unit): Int {
        val end = s.indexOf('`', i + 1)
        if (end <= i + 1) return -1
        flush()
        styled(CODE) { append(s.substring(i + 1, end)) }
        return end + 1
    }

    private fun AnnotatedString.Builder.spoiler(s: String, i: Int, flush: () -> Unit): Int {
        val end = s.indexOf("!<", i + 2)
        if (end <= i + 2) return -1
        flush()
        val inner = s.substring(i + 2, end).trim()
        val id = spoilers++
        when {
            plain -> append("▒".repeat(inner.length.coerceIn(3, 8)))
            id in revealed -> withStyle(SPOILER_SHOWN) { appendInline(inner) }
            else -> withLink(LinkAnnotation.Clickable(tag = "spoiler:$id", styles = TextLinkStyles(SPOILER_HIDDEN)) { onReveal(id) }) {
                // the text is there, just the color of its box
                append(inner)
            }
        }
        return end + 2
    }

    private fun AnnotatedString.Builder.emphasis(s: String, i: Int, c: Char, flush: () -> Unit): Int {
        // "_" inside a word (snake_case) is just a "_"
        if (c == '_' && i > 0 && s[i - 1].isLetterOrDigit()) return -1
        val double = i + 1 < s.length && s[i + 1] == c
        val delim = if (double) "$c$c" else "$c"
        return wrapped(s, i, delim, if (double) BOLD else ITALIC, flush)
    }

    /** [delim]text[delim] with [style]; the text can't start or end with a space */
    private fun AnnotatedString.Builder.wrapped(s: String, i: Int, delim: String, style: SpanStyle, flush: () -> Unit): Int {
        val from = i + delim.length
        if (from >= s.length || s[from].isWhitespace()) return -1
        val end = findClose(s, from, delim)
        if (end < 0) return -1
        flush()
        styled(style) { appendInline(s.substring(from, end)) }
        return end + delim.length
    }

    private fun findClose(s: String, from: Int, delim: String): Int {
        val c = delim[0]
        var j = from + 1
        while (j < s.length) {
            val k = s.indexOf(c, j)
            if (k < 0) return -1
            var runEnd = k
            while (runEnd < s.length && s[runEnd] == c) runEnd++
            val run = runEnd - k
            val canClose = !s[k - 1].isWhitespace() && s[k - 1] != '\\' &&
                !(c == '_' && runEnd < s.length && s[runEnd].isLetterOrDigit())
            if (canClose) {
                // "***x***": the bold closes on the run's last pair, leaving "*x*" inside it
                if (delim.length == 2 && run >= 2) return runEnd - 2
                // a single one skips a "**" that's bold inside it
                if (delim.length == 1 && run != 2) return runEnd - 1
            }
            j = runEnd
        }
        return -1
    }

    private fun AnnotatedString.Builder.superscript(s: String, i: Int, flush: () -> Unit): Int {
        if (i + 1 >= s.length) return -1
        val inner: String
        val end: Int
        if (s[i + 1] == '(') {
            val close = matchingParen(s, i + 1)
            if (close < 0) return -1
            inner = s.substring(i + 2, close)
            end = close + 1
        } else {
            var k = i + 1
            while (k < s.length && !s[k].isWhitespace()) k++
            if (k == i + 1) return -1
            inner = s.substring(i + 1, k)
            end = k
        }
        flush()
        styled(SUPERSCRIPT) { appendInline(inner) }
        return end
    }

    private fun matchingParen(s: String, open: Int): Int {
        var depth = 0
        for (k in open until s.length) {
            when (s[k]) {
                '(' -> depth++
                ')' -> if (--depth == 0) return k
            }
        }
        return -1
    }

    private fun AnnotatedString.Builder.markdownLink(s: String, i: Int, flush: () -> Unit): Int {
        val m = MD_LINK.matchAt(s, i) ?: return -1
        flush()
        // reddit's editor escapes a url's "_" as "\_"
        val url = m.groupValues[2].replace(Regex("""\\(?=[\\`*_{}\[\]()#+\-.!|~^])"""), "")
        link(absoluteUrl(url)) { appendInline(m.groupValues[1]) }
        return m.range.last + 1
    }

    private fun AnnotatedString.Builder.bareLink(s: String, i: Int, flush: () -> Unit): Int {
        if (i > 0 && s[i - 1].isLetterOrDigit()) return -1
        val m = BARE_URL.matchAt(s, i) ?: return -1
        var url = m.value
        while (url.isNotEmpty() && url.last() in TRAILING_PUNCTUATION) url = url.dropLast(1)
        // a ")" that closes one opened in the url (a wikipedia link) stays; one closing the sentence doesn't
        while (url.endsWith(")") && url.count { it == ')' } > url.count { it == '(' }) url = url.dropLast(1)
        if (url.length <= "https://".length) return -1
        flush()
        link(url) { append(url) }
        return i + url.length
    }

    private fun AnnotatedString.Builder.redditName(s: String, i: Int, flush: () -> Unit): Int {
        if (i > 0 && (s[i - 1].isLetterOrDigit() || s[i - 1] == '/' || s[i - 1] == '_')) return -1
        val m = REDDIT_NAME.matchAt(s, i) ?: return -1
        flush()
        link(absoluteUrl(m.value)) { append(m.value) }
        return m.range.last + 1
    }

    private fun AnnotatedString.Builder.link(url: String, label: AnnotatedString.Builder.() -> Unit) {
        if (plain) label() else withLink(LinkAnnotation.Clickable(tag = url, styles = LINK_STYLES) { onLink(url) }) { label() }
    }

    /** a reddit-relative link ("/r/space", "r/space", "/u/name") made a full one */
    private fun absoluteUrl(url: String): String = when {
        url.startsWith("http://") || url.startsWith("https://") -> url
        url.startsWith("/") -> "https://www.reddit.com$url"
        url.startsWith("r/") || url.startsWith("u/") -> "https://www.reddit.com/$url"
        url.startsWith("www.") -> "https://$url"
        else -> url
    }

    private companion object {
        const val ESCAPABLE = "\\`*_{}[]()#+-.!|~^>&<"
        // not part of a bare url when it ends one
        const val TRAILING_PUNCTUATION = ".,;:!?\"'*"

        // [text](url) — the url may hold one level of parentheses, ie: a wikipedia link
        val MD_LINK = Regex("""\[((?:[^\[\]]|\[[^\[\]]*])+)]\(\s*((?:[^()\s]|\([^()\s]*\))+)(?:\s+"[^"]*")?\s*\)""")
        val BARE_URL = Regex("""https?://[^\s<>\[\]]+""")
        val REDDIT_NAME = Regex("""/?[ru]/[A-Za-z0-9_-]{2,}""")

        val BOLD = SpanStyle(fontWeight = FontWeight.Bold)
        val ITALIC = SpanStyle(fontStyle = FontStyle.Italic)
        val STRIKE = SpanStyle(textDecoration = TextDecoration.LineThrough)
        val CODE = SpanStyle(fontFamily = FontFamily.Monospace, background = Colors.CodeBackground)
        val SUPERSCRIPT = SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.75.em)
        val SPOILER_HIDDEN = SpanStyle(color = Colors.Spoiler, background = Colors.Spoiler)
        val SPOILER_SHOWN = SpanStyle(background = Colors.Spoiler)
        val LINK_STYLES = TextLinkStyles(style = SpanStyle(color = Colors.Link, textDecoration = TextDecoration.Underline))
    }
}
