package app.recalliq.domain.text

/**
 * A chat exported from WhatsApp ("Export chat" → .txt), split into one searchable piece per day.
 * Lines look like "18/12/26, 9:41 pm - Name: message" or "[18/12/2026, 21:41:05] Name: message".
 */
object ChatExport {
    data class Day(val date: String, val text: String)

    private val LINE = Regex("""^\u200E?\[?(\d{1,2})[/.-](\d{1,2})[/.-](\d{2,4}),?\s+(\d{1,2}[:.]\d{2}(?:[:.]\d{2})?\s*(?:[ap]\.?\s?m\.?)?)\]?\s*(?:-\s*)?([^:]{1,60}):\s?(.*)$""", RegexOption.IGNORE_CASE)
    /** Placeholders that carry nothing to search. */
    private val SKIP = Regex("""^(?:<media omitted>|<attached:.*>|image omitted|video omitted|sticker omitted|audio omitted|gif omitted|this message was deleted|you deleted this message|null|missed (?:voice|video) call)$""", RegexOption.IGNORE_CASE)

    /** [dayFirst]: WhatsApp writes dates in the phone's order; Indian phones put the day first. */
    fun parse(text: String, chatName: String, dayFirst: Boolean = true): List<Day> {
        val days = LinkedHashMap<String, StringBuilder>()
        var current: StringBuilder? = null
        for (raw in text.lineSequence()) {
            val m = LINE.matchEntire(raw.trim())
            if (m == null) {
                // A message that runs over several lines.
                if (raw.isNotBlank()) current?.append(' ')?.append(raw.trim())
                continue
            }
            val (a, b, y, _, who, message) = m.destructured
            if (SKIP.matches(message.trim())) { current = null; continue }
            val (d, mo) = if (dayFirst) a to b else b to a
            val year = if (y.length == 2) "20$y" else y
            val date = "%s-%02d-%02d".format(year, mo.toInt(), d.toInt())
            current = days.getOrPut(date) { StringBuilder("Chat with $chatName\n") }.also { it.append('\n').append(who.trim()).append(": ").append(message.trim()) }
        }
        return days.map { (date, sb) -> Day(date, sb.toString()) }
    }
}
