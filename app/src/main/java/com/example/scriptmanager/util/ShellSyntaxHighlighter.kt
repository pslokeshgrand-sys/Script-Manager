package com.example.scriptmanager.util

import android.content.Context
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.core.content.ContextCompat
import com.example.scriptmanager.R

object ShellSyntaxHighlighter {

    private val KEYWORDS = Regex(
        """\b(if|then|else|elif|fi|for|while|until|do|done|case|esac|in|function|return|exit|break|continue|export|local|readonly|unset|shift|set|trap|eval|exec|source|echo|printf|read|test|true|false|command)\b"""
    )
    private val VARIABLES = Regex("""\$\{[^}]+\}|\$[A-Za-z_][A-Za-z0-9_]*|\$[@*#?$!0-9-]""")
    private val STRINGS = Regex(""""(\\.|[^"\\])*"|'[^']*'""")
    private val NUMBERS = Regex("""\b\d+\b""")
    private val COMMENTS = Regex("""(^|\s)#.*$""", RegexOption.MULTILINE)
    private val SHEBANG = Regex("""^#!.*$""")

    fun highlightEditable(context: Context, editable: Spannable) {
        val existingSpans = editable.getSpans(0, editable.length, ForegroundColorSpan::class.java)
        for (span in existingSpans) {
            editable.removeSpan(span)
        }
        applyColors(context, editable.toString(), editable)
    }

    fun highlightWithLineNumbers(context: Context, content: String): CharSequence {
        if (content.isEmpty()) return ""
        val numbered = Formatters.formatWithLineNumbers(content)
        val lines = content.split("\n")
        val width = lines.size.toString().length.coerceAtLeast(2)
        val gutterLen = width + 2

        val commentColor = ContextCompat.getColor(context, R.color.syntax_comment)
        val keywordColor = ContextCompat.getColor(context, R.color.syntax_keyword)
        val stringColor = ContextCompat.getColor(context, R.color.syntax_string)
        val variableColor = ContextCompat.getColor(context, R.color.syntax_variable)
        val numberColor = ContextCompat.getColor(context, R.color.syntax_number)
        val lineNumColor = ContextCompat.getColor(context, R.color.code_line_number)

        val builder = SpannableStringBuilder(numbered)
        var offset = 0
        lines.forEachIndexed { index, line ->
            val numEnd = (offset + gutterLen).coerceAtMost(builder.length)
            builder.setSpan(
                ForegroundColorSpan(lineNumColor),
                offset,
                numEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            val codeStart = offset + gutterLen
            if (line.isNotEmpty() && codeStart <= builder.length) {
                applyLineColors(
                    text = line,
                    offset = codeStart,
                    isFirstLine = index == 0,
                    target = builder,
                    commentColor = commentColor,
                    keywordColor = keywordColor,
                    stringColor = stringColor,
                    variableColor = variableColor,
                    numberColor = numberColor
                )
            }
            offset += gutterLen + line.length + if (index < lines.lastIndex) 1 else 0
        }
        return builder
    }

    private fun applyColors(context: Context, text: String, target: Spannable) {
        if (text.isEmpty() || text.length > MAX_HIGHLIGHT_CHARS) return
        val commentColor = ContextCompat.getColor(context, R.color.syntax_comment)
        val keywordColor = ContextCompat.getColor(context, R.color.syntax_keyword)
        val stringColor = ContextCompat.getColor(context, R.color.syntax_string)
        val variableColor = ContextCompat.getColor(context, R.color.syntax_variable)
        val numberColor = ContextCompat.getColor(context, R.color.syntax_number)

        NUMBERS.findAll(text).forEach { m ->
            target.setSpan(ForegroundColorSpan(numberColor), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        KEYWORDS.findAll(text).forEach { m ->
            target.setSpan(ForegroundColorSpan(keywordColor), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        STRINGS.findAll(text).forEach { m ->
            target.setSpan(ForegroundColorSpan(stringColor), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        VARIABLES.findAll(text).forEach { m ->
            target.setSpan(ForegroundColorSpan(variableColor), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        COMMENTS.findAll(text).forEach { m ->
            val hashIdx = text.indexOf('#', m.range.first)
            if (hashIdx >= 0) {
                target.setSpan(ForegroundColorSpan(commentColor), hashIdx, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        SHEBANG.find(text)?.let { m ->
            target.setSpan(ForegroundColorSpan(keywordColor), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun applyLineColors(
        text: String,
        offset: Int,
        isFirstLine: Boolean,
        target: Spannable,
        commentColor: Int,
        keywordColor: Int,
        stringColor: Int,
        variableColor: Int,
        numberColor: Int
    ) {
        if (isFirstLine && text.startsWith("#!")) {
            target.setSpan(ForegroundColorSpan(keywordColor), offset, offset + text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return
        }
        if (text.trimStart().startsWith("#")) {
            target.setSpan(ForegroundColorSpan(commentColor), offset, offset + text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return
        }
        NUMBERS.findAll(text).forEach { m ->
            target.setSpan(ForegroundColorSpan(numberColor), offset + m.range.first, offset + m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        KEYWORDS.findAll(text).forEach { m ->
            target.setSpan(ForegroundColorSpan(keywordColor), offset + m.range.first, offset + m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        STRINGS.findAll(text).forEach { m ->
            target.setSpan(ForegroundColorSpan(stringColor), offset + m.range.first, offset + m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        VARIABLES.findAll(text).forEach { m ->
            target.setSpan(ForegroundColorSpan(variableColor), offset + m.range.first, offset + m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val hashIdx = findCommentStart(text)
        if (hashIdx >= 0) {
            target.setSpan(ForegroundColorSpan(commentColor), offset + hashIdx, offset + text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun findCommentStart(line: String): Int {
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (i in line.indices) {
            val c = line[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && !inSingle) {
                escaped = true
                continue
            }
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble
            } else if (c == '#' && !inSingle && !inDouble && (i == 0 || line[i - 1].isWhitespace())) {
                return i
            }
        }
        return -1
    }

    private const val MAX_HIGHLIGHT_CHARS = 60_000
}
