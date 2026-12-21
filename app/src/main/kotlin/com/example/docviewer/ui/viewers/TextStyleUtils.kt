package com.example.docviewer.ui.viewers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import com.example.docviewer.model.TextRun

private val HighlightColor = Color(0xFFFFEB3B)
private val HighlightTextColor = Color(0xFF000000)
private val LinkColorLight = Color(0xFF1D4ED8)
private val LinkColorDark = Color(0xFF60A5FA)
private val LinkColorHighContrast = Color(0xFF00E5FF)

private val URL_REGEX = Regex(
    """((?:https?://|mailto:)[^\s<>()\[\]"']+|www\.[a-zA-Z0-9\-]+\.[a-zA-Z]{2,}[^\s<>()\[\]"']*)""",
    RegexOption.IGNORE_CASE,
)

data class StyledParagraphResult(
    val annotated: AnnotatedString,
    val maxFontSizeSp: Float,
)

private val ALLOWED_URL_SCHEMES = setOf("http", "https", "mailto")

fun openUrlSafely(context: Context, rawUrl: String) {
    val cleaned = rawUrl
        .filter { it >= ' ' && it != '\u007F' }
        .trim()
        .trimEnd('.', ',', ';', ')', ']', '!')
    if (cleaned.isEmpty()) return

    val normalized = when {
        cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true) ||
            cleaned.startsWith("mailto:", ignoreCase = true) -> cleaned
        cleaned.startsWith("www.", ignoreCase = true) -> "https://$cleaned"
        !cleaned.contains("://") && !cleaned.contains(':') -> "https://$cleaned"
        else -> {
            Toast.makeText(context, "Blocked unsupported link scheme.", Toast.LENGTH_SHORT).show()
            return
        }
    }

    val parsed = runCatching { Uri.parse(normalized) }.getOrNull()
    val scheme = parsed?.scheme?.lowercase()
    if (parsed == null || scheme !in ALLOWED_URL_SCHEMES) {
        Toast.makeText(context, "Blocked unsupported link scheme.", Toast.LENGTH_SHORT).show()
        return
    }

    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "Unable to open link: $normalized", Toast.LENGTH_SHORT).show()
    }
}

fun extractFirstUrl(text: String): String? =
    URL_REGEX.find(text)?.value?.trimEnd('.', ',', ';', ')', ']', '!')

fun buildStyledParagraph(
    runs: List<TextRun>,
    searchQuery: String = "",
    baseFontSizeSp: Float,
    fontScale: Float = 1f,
    sourceScaleFactor: Float = 1f,
    defaultBold: Boolean = false,
    darkSurface: Boolean = false,
    highContrast: Boolean = false,
    onOpenUrl: ((String) -> Unit)? = null,
): StyledParagraphResult {
    var maxFontSp = baseFontSizeSp
    val linkColor = when {
        highContrast -> LinkColorHighContrast
        darkSurface -> LinkColorDark
        else -> LinkColorLight
    }

    val annotated = buildAnnotatedString {
        val query = searchQuery.trim()
        for (run in runs) {
            val start = length
            append(run.text)
            val end = length

            val scaledRunSize = run.fontSizeSp
                ?.times(sourceScaleFactor)
                ?.times(fontScale)
                ?.coerceIn(11f, 48f)
            val effectiveSize = scaledRunSize ?: baseFontSizeSp
            if (effectiveSize > maxFontSp) maxFontSp = effectiveSize

            val hasExplicitLink = !run.linkUrl.isNullOrBlank()
            val decorations = buildList {
                if (run.underline || hasExplicitLink) add(TextDecoration.Underline)
                if (run.strikethrough) add(TextDecoration.LineThrough)
            }
            val textDecoration = when (decorations.size) {
                0 -> null
                1 -> decorations[0]
                else -> TextDecoration.combine(decorations)
            }

            val rawColor = if (highContrast) null else parseHexColor(run.colorHex)
            val adaptedColor = when {
                hasExplicitLink -> linkColor
                rawColor != null && darkSurface && rawColor.luminance() < 0.25f -> null
                else -> rawColor
            }

            addStyle(
                style = SpanStyle(
                    fontWeight = if (run.bold || defaultBold) FontWeight.Bold else null,
                    fontStyle = if (run.italic) FontStyle.Italic else null,
                    textDecoration = textDecoration,
                    color = adaptedColor ?: Color.Unspecified,
                    fontSize = effectiveSize.sp,
                ),
                start = start,
                end = end,
            )

            // Attach 1-tap clickable LinkAnnotation for explicit Office hyperlinks
            val explicitUrl = run.linkUrl
            if (!explicitUrl.isNullOrBlank() && onOpenUrl != null) {
                addLink(
                    url = LinkAnnotation.Url(
                        url = explicitUrl,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                            )
                        ),
                        linkInteractionListener = { onOpenUrl(explicitUrl) },
                    ),
                    start = start,
                    end = end,
                )
            } else if (onOpenUrl != null) {
                // Auto-detect plain-text URLs inside runs and make them 1-tap clickable
                for (match in URL_REGEX.findAll(run.text)) {
                    val matchedUrl = match.value.trimEnd('.', ',', ';', ')', ']', '!')
                    val matchStart = start + match.range.first
                    val matchEnd = matchStart + matchedUrl.length
                    if (matchEnd > matchStart) {
                        addLink(
                            url = LinkAnnotation.Url(
                                url = matchedUrl,
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = linkColor,
                                        textDecoration = TextDecoration.Underline,
                                    )
                                ),
                                linkInteractionListener = { onOpenUrl(matchedUrl) },
                            ),
                            start = matchStart,
                            end = matchEnd,
                        )
                    }
                }
            }

            if (query.isNotEmpty()) {
                var matchIdx = run.text.indexOf(query, ignoreCase = true)
                while (matchIdx >= 0) {
                    addStyle(
                        style = SpanStyle(
                            background = HighlightColor,
                            color = HighlightTextColor,
                            fontWeight = FontWeight.Bold,
                        ),
                        start = start + matchIdx,
                        end = start + matchIdx + query.length,
                    )
                    matchIdx = run.text.indexOf(query, startIndex = matchIdx + query.length, ignoreCase = true)
                }
            }
        }
    }

    return StyledParagraphResult(annotated = annotated, maxFontSizeSp = maxFontSp)
}

fun buildHighlightedPlainText(
    text: String,
    searchQuery: String,
    darkSurface: Boolean = false,
    highContrast: Boolean = false,
    onOpenUrl: ((String) -> Unit)? = null,
): AnnotatedString {
    val linkColor = when {
        highContrast -> LinkColorHighContrast
        darkSurface -> LinkColorDark
        else -> LinkColorLight
    }
    return buildAnnotatedString {
        append(text)
        if (onOpenUrl != null) {
            for (match in URL_REGEX.findAll(text)) {
                val matchedUrl = match.value.trimEnd('.', ',', ';', ')', ']', '!')
                val s = match.range.first
                val e = s + matchedUrl.length
                if (e > s) {
                    addLink(
                        url = LinkAnnotation.Url(
                            url = matchedUrl,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline,
                                )
                            ),
                            linkInteractionListener = { onOpenUrl(matchedUrl) },
                        ),
                        start = s,
                        end = e,
                    )
                }
            }
        }
        val query = searchQuery.trim()
        if (query.isNotEmpty()) {
            var idx = text.indexOf(query, ignoreCase = true)
            while (idx >= 0) {
                addStyle(
                    style = SpanStyle(
                        background = HighlightColor,
                        color = HighlightTextColor,
                        fontWeight = FontWeight.Bold,
                    ),
                    start = idx,
                    end = idx + query.length,
                )
                idx = text.indexOf(query, startIndex = idx + query.length, ignoreCase = true)
            }
        }
    }
}

private fun parseHexColor(hex: String?): Color? {
    if (hex == null || hex.length != 6) return null
    val rgb = hex.toLongOrNull(16) ?: return null
    return Color(0xFF000000L or rgb)
}
