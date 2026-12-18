package app.recalliq.domain.model

/** Where an item came from. See docs/ARCHITECTURE.md §6 for the full list. */
enum class SourceKind { SCREENSHOT, PHOTO, PDF, SMS, CAMERA_SCAN, SHARED, SAMPLE, FILE, CONTACT, CHAT }

/** What the item is about, decided by the fact extractor. */
enum class ItemKind { TRAVEL, WIFI, RECEIPT, BILL, CONTACT, ID, NOTE, OFFER }

/**
 * One labelled value read from an item, e.g. key = "pnr", label = "PNR", value = "SB4KRT".
 * [holder] is the person a phone or ID number belongs to, when the text says so.
 */
data class Fact(val key: String, val label: String, val value: String, val holder: String? = null)

/** A recognised word and its box in the source image, used to highlight the answer. */
data class WordBox(val text: String, val x: Int, val y: Int, val w: Int, val h: Int)

data class MemoryItem(
    val id: String,
    val source: SourceKind,
    /** ISO-8601 date or date-time. */
    val savedAt: String,
    val kind: ItemKind,
    val title: String,
    val text: String,
    val facts: List<Fact> = emptyList(),
    val words: List<WordBox> = emptyList(),
    /** content:// or asset path of the original, if there is one. */
    val sourceUri: String? = null,
    val vector: FloatArray = FloatArray(0),
) {
    fun fact(key: String): String? = facts.firstOrNull { it.key == key }?.value

    /** The day part of [savedAt], for display. */
    val savedOn: String get() = savedAt.take(10)

    // FloatArray breaks data-class equality; identity is the id.
    override fun equals(other: Any?) = other is MemoryItem && other.id == id
    override fun hashCode() = id.hashCode()
}

/** A search result. [coverage] is the rarity-weighted share of query words the item contains. */
data class Hit(val item: MemoryItem, val coverage: Double, val score: Double)

sealed interface Answer {
    /**
     * Several people, accounts or connections fit: ask which. [preselected] is the one the user picked
     * before, shown straight away with a way to change it.
     */
    data class Choose(val question: String, val choices: List<Choice>, val topic: String, val preselected: Int? = null) : Answer

    /** A word in the question that names someone ReCalliQ does not know yet, such as "chinnanna". */
    data class WhoIs(val term: String, val question: String) : Answer

    /** Nothing on the phone matches well enough. We say so instead of guessing. */
    data object NotFound : Answer

    /** An exact value read from a stored fact. Instant, no model involved. */
    data class Exact(
        val value: String,
        val label: String,
        val sentence: String,
        val item: MemoryItem,
        /** True when the question asked for exactly this fact. */
        val direct: Boolean,
    ) : Answer

    /** The asked fact was found in several equally relevant items, newest first. */
    data class Several(val answers: List<Exact>) : Answer

    /** One answer for a person's number or ID, with up to two other possible matches. */
    data class Best(val best: Exact, val others: List<Exact>, val ambiguous: Boolean) : Answer

    /** The name appears in these items, but none of them ties a matching number to it. [title] says what was missing. */
    data class Mentions(val items: List<MemoryItem>, val title: String? = null) : Answer

    /** Written by the on-device language model from the cited items. */
    data class Generated(val text: String, val citations: List<MemoryItem>) : Answer
}

/** Which engine produced an answer, for the benchmark dashboard. */
enum class AnswerEngineKind { FAST_PATH, SLM_GPU, SLM_CPU, SLM_NPU }

data class AskResult(
    val answer: Answer,
    val hits: List<Hit>,
    val elapsedMs: Long,
    val engine: AnswerEngineKind,
    /** A one-line suggestion shown under the answer, such as adding your name in About you. */
    val tip: String? = null,
    /** The kind of question, for remembering which answer the user prefers. */
    val topic: String? = null,
    /** The question as understood in English, when it was asked in Telugu, Hindi or a mix. */
    val understood: String? = null,
    /** The question's language needs its translation pack (ISO code), offered as a Download. */
    val needsLanguagePack: String? = null,
)

data class Choice(val label: String, val answer: Answer.Exact)

/** Who "my", "me" and "my wife" are. Set by the user in Privacy → About you; stored encrypted on the phone. */
data class Profile(
    val name: String = "",
    val family: List<FamilyMember> = emptyList(),
    /** Words the user taught: "chinnanna" → "Ravi Kumar", or "relation:brother". They win over built-in relation words. */
    val aliases: Map<String, String> = emptyMap(),
    /** Choices the user made, by kind of question: "bill electricity" → the connection picked. */
    val picks: Map<String, Pick> = emptyMap(),
)

/** [key] is a choice label ("••4521 · Ravi Kumar") or "item:<id>" for "Not right?"; [count] times picked. */
data class Pick(val key: String, val count: Int = 1)

data class FamilyMember(val relation: String, val name: String)
