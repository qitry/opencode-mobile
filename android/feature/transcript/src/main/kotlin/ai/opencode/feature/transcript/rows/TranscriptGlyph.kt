package ai.opencode.feature.transcript.rows

import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.server.model.OpenCodeToolCall
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object TranscriptGlyphMetrics {
    const val opticalScale = 1.1f
    val spacing: Dp = 6.dp
    val opticalOffset: Dp = 0.5.dp
}

@Composable
internal fun glyphSize(style: TextStyle): Dp {
    val fontSize = style.fontSize.takeIf { it.isSp } ?: 14.sp
    return with(LocalDensity.current) { fontSize.toDp() * TranscriptGlyphMetrics.opticalScale }
}

@Composable
internal fun glyphFirstLineTop(style: TextStyle): Dp {
    val size = glyphSize(style)
    val line = if (style.lineHeight.isSp) with(LocalDensity.current) { style.lineHeight.toDp() } else size * 1.4f
    return ((line - size) / 2).coerceAtLeast(0.dp)
}

@Composable
internal fun TranscriptGlyph(
    symbol: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    OpenCodeIcon(
        symbol,
        contentDescription = null,
        modifier = modifier.offset(y = TranscriptGlyphMetrics.opticalOffset),
        size = glyphSize(style),
        tint = color,
    )
}

internal object ToolGlyph {
    const val Thought = "sparkles"
    const val Subagent = "person.2"
    const val Fallback = "hammer.fill"
    const val Question = "questionmark"

    fun symbolFor(call: OpenCodeToolCall): String = symbolFor(call.name)

    fun symbolFor(row: InlineToolRow): String = when (val kind = row.kind) {
        is InlineToolRow.Kind.Tool -> symbolFor(kind.call.name)
        is InlineToolRow.Kind.Reads -> symbolFor("read")
        is InlineToolRow.Kind.Notice -> noticeSymbol(kind.text)
    }

    fun symbolFor(name: String): String {
        val normalized = name.lowercase().removePrefix("opencode_")
        return when (normalized) {
            "shell", "bash", "terminal" -> "terminal"
            "execute", "script" -> "chevron.left.forwardslash.chevron.right"
            "read", "doc", "file" -> "doc.plaintext"
            "edit", "patch", "apply_patch", "multiedit", "image_edit" -> "pencil"
            "write", "create" -> "square.and.pencil"
            "grep", "search", "codemode_search" -> "magnifyingglass"
            "glob" -> "folder"
            "list" -> "list.bullet"
            "webfetch", "fetch", "websearch" -> "globe"
            "todowrite", "todo", "todoread" -> "checklist"
            "task", "subagent", "agent" -> Subagent
            "question" -> Question
            "skill" -> "sparkles"
            "llm", "model" -> "cpu"
            "image", "image_generate" -> "photo"
            else -> Fallback
        }
    }

    private fun noticeSymbol(text: String): String = when {
        text.startsWith("Shell", ignoreCase = true) -> symbolFor("shell")
        text.contains("subagent", ignoreCase = true) || text.contains("agent", ignoreCase = true) -> Subagent
        text.contains("finished", ignoreCase = true) ||
            text.contains("failed", ignoreCase = true) ||
            text.contains("interrupted", ignoreCase = true) -> Subagent
        else -> Fallback
    }
}
