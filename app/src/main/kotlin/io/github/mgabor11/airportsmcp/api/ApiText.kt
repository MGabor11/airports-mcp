package io.github.mgabor11.airportsmcp.api

/** Far above what is normal: the longest name in a few pages of 100 had 46 characters (December 2026). */
internal const val MAX_TEXT_LENGTH = 200

private const val CUT_MARK = "…"

/** Every kind of line break, and the other control characters. */
private val lineBreaks = Regex("""[\p{Cc}\p{Zl}\p{Zp}]+""")

/**
 * Characters that nobody sees, but the model reads: those that change the direction of the text, and the Unicode tags,
 * which can spell out a hidden instruction. Other invisible characters stay, because some scripts need them in names.
 */
private val hiddenCharacters = Regex("""[\u061C\u200E\u200F\u202A-\u202E\u2066-\u2069\x{E0000}-\x{E007F}]""")

/**
 * Makes a text from the API safe to show to the model. Every text that leaves this package has to pass through here,
 * except a cursor, which has its own check.
 *
 * A line break is replaced, because the rest of the text could pass for a line of ours, such as another airport or the
 * source. An overlong text is cut to [MAX_TEXT_LENGTH] characters, including the mark that shows the cut.
 */
internal fun String.toSafeText(): String {
    val line = replace(hiddenCharacters, "").replace(lineBreaks, " ")
    if (line.length <= MAX_TEXT_LENGTH) return line
    val start = line.take(MAX_TEXT_LENGTH - CUT_MARK.length)
    // A character such as an emoji takes two places in a string. Half of one is not valid text.
    return (if (start.last().isHighSurrogate()) start.dropLast(1) else start) + CUT_MARK
}
