package app.recalliq.domain.usecase

import app.recalliq.domain.model.MemoryItem

/** Small, grounded prompt: the question plus the top snippets only (keeps time-to-first-token low). */
object BuildPrompt {
    private const val MAX_CHARS_PER_ITEM = 600

    operator fun invoke(question: String, context: List<MemoryItem>): String = buildString {
        appendLine("You answer questions about the user's own saved items. Use only the items below.")
        appendLine("Cite items as [1], [2]. If the answer is not in the items, say you could not find it.")
        appendLine()
        context.forEachIndexed { i, item ->
            appendLine("[${i + 1}] ${item.title} (${item.kind.name.lowercase()}, saved ${item.savedAt})")
            appendLine(item.text.take(MAX_CHARS_PER_ITEM))
            appendLine()
        }
        append("Question: ").appendLine(question)
        append("Answer:")
    }

    /** Asks the model to pick one numbered candidate. The reply is checked, never shown. */
    fun choice(question: String, candidates: List<String>): String = buildString {
        appendLine("Which candidate answers the question? Reply with the candidate number only, or none.")
        append("Question: ").appendLine(question)
        candidates.forEachIndexed { i, c -> appendLine("${i + 1}. ${c.take(MAX_CHARS_PER_ITEM / 3)}") }
        append("Candidate number:")
    }
}
