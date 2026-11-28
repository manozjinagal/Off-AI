package com.offai.app

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The pieces a reply is made of. Kept simple: what small models actually produce. */
sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val indent: Int, val text: String) : MdBlock
    data class Numbered(val indent: Int, val number: String, val text: String) : MdBlock
    data class Code(val language: String, val code: String) : MdBlock
}

private val headingRe = Regex("^(#{1,6})\\s+(.*)$")
private val bulletRe = Regex("^(\\s*)[-*•+]\\s+(.*)$")
private val numberRe = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")

fun parseMarkdown(text: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val paragraph = StringBuilder()
    fun flush() {
        if (paragraph.isNotBlank()) blocks.add(MdBlock.Paragraph(paragraph.toString().trim()))
        paragraph.clear()
    }
    val lines = text.lines()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.startsWith("```") -> {
                flush()
                val lang = trimmed.removePrefix("```").trim()
                val code = StringBuilder()
                i++
                // Collect until the closing fence (or the end, while the reply is still streaming).
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(lines[i])
                    i++
                }
                blocks.add(MdBlock.Code(lang, code.toString()))
            }
            trimmed.isEmpty() -> flush()
            headingRe.matches(trimmed) -> {
                flush()
                val m = headingRe.find(trimmed)!!
                blocks.add(MdBlock.Heading(m.groupValues[1].length, m.groupValues[2]))
            }
            bulletRe.matches(line) && !trimmed.startsWith("**") -> {
                flush()
                val m = bulletRe.find(line)!!
                blocks.add(MdBlock.Bullet(m.groupValues[1].length / 2, m.groupValues[2]))
            }
            numberRe.matches(line) -> {
                flush()
                val m = numberRe.find(line)!!
                blocks.add(MdBlock.Numbered(m.groupValues[1].length / 2, m.groupValues[2], m.groupValues[3]))
            }
            else -> {
                if (paragraph.isNotEmpty()) paragraph.append('\n')
                paragraph.append(line)
            }
        }
        i++
    }
    flush()
    return blocks
}

/** Handles **bold**, __bold__, `inline code` and *italic*. */
fun inlineMarkdown(text: String, codeBackground: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    var bold = false
    var italic = false
    while (i < text.length) {
        val c = text[i]
        when {
            (text.startsWith("**", i) || text.startsWith("__", i)) -> {
                bold = !bold
                i += 2
            }
            c == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(c); i++
                }
            }
            c == '*' && i + 1 < text.length && !text[i + 1].isWhitespace() && !italic &&
                text.indexOf('*', i + 1) > i + 1 -> {
                italic = true; i++
            }
            c == '*' && italic -> {
                italic = false; i++
            }
            else -> {
                val style = SpanStyle(
                    fontWeight = if (bold) FontWeight.Bold else null,
                    fontStyle = if (italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
                )
                withStyle(style) { append(c) }
                i++
            }
        }
    }
}

@Composable
fun MarkdownText(text: String, color: Color, modifier: Modifier = Modifier) {
    val blocks = remember(text) { parseMarkdown(text) }
    val codeBg = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Paragraph -> Text(inlineMarkdown(block.text, codeBg), color = color)
                is MdBlock.Heading -> Text(
                    inlineMarkdown(block.text, codeBg),
                    color = color,
                    fontWeight = FontWeight.Bold,
                    fontSize = when (block.level) { 1 -> 20.sp; 2 -> 18.sp; else -> 16.sp },
                )
                is MdBlock.Bullet -> ListRow("•", block.indent, block.text, color, codeBg)
                is MdBlock.Numbered -> ListRow("${block.number}.", block.indent, block.text, color, codeBg)
                is MdBlock.Code -> CodeBlock(block)
            }
        }
    }
}

@Composable
private fun ListRow(marker: String, indent: Int, text: String, color: Color, codeBg: Color) {
    Row(Modifier.padding(start = (indent * 14).dp)) {
        Text(marker, color = color, modifier = Modifier.width(22.dp))
        Text(inlineMarkdown(text, codeBg), color = color)
    }
}

@Composable
private fun CodeBlock(block: MdBlock.Code) {
    val clipboard = LocalClipboardManager.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF1E1E24), RoundedCornerShape(10.dp))
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                block.language.ifBlank { "code" },
                color = Color(0xFF9AA0AA),
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { clipboard.setText(AnnotatedString(block.code)) }) {
                Text("Copy", fontSize = 12.sp, color = Color(0xFF7FD1AE))
            }
        }
        Text(
            block.code,
            color = Color(0xFFE6E6E6),
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            softWrap = false,
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        )
    }
}

/** Turns a markdown line into something pleasant to read aloud. */
fun cleanForSpeech(text: String): String = text
    .replace(Regex("^\\s*#{1,6}\\s+"), "")
    .replace(Regex("^\\s*[-*•+]\\s+"), "")
    .replace("**", "")
    .replace("__", "")
    .replace("`", "")
    .replace("*", "")
    .trim()
