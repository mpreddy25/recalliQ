package app.recalliq.domain.usecase

import app.recalliq.domain.answer.FastPathAnswerer
import app.recalliq.domain.answer.OfferTracker
import app.recalliq.domain.answer.BillTracker
import app.recalliq.domain.answer.FollowUp
import app.recalliq.domain.text.QueryNormalizer
import java.time.LocalDate
import app.recalliq.domain.answer.PeopleInQuestion
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.AnswerEngineKind
import app.recalliq.domain.model.AskResult
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.Profile
import app.recalliq.domain.port.AnswerEngine
import app.recalliq.domain.port.Embedder
import app.recalliq.domain.port.LlmBackend
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.QueryTranslator
import app.recalliq.domain.search.HybridRanker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fast path first, language model only when needed:
 * 1. Rank candidates (full-text + vectors). Below the coverage threshold -> "not found", no guessing.
 * 2. If a stored fact answers the question directly, return it (no model loaded, ~ms).
 * 3. Otherwise, if a model has been imported, let it answer from the top hits only, with citations.
 */
class AskQuestionUseCase(
    private val repository: MemoryRepository,
    private val embedder: Embedder,
    private val ranker: HybridRanker = HybridRanker(),
    private val fastPath: FastPathAnswerer = FastPathAnswerer(),
    private val slm: AnswerEngine? = null,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val profile: suspend () -> Profile = { Profile() },
    private val dismissedOffers: suspend () -> Set<String> = { emptySet() },
    private val today: () -> LocalDate = LocalDate::now,
    private val translator: QueryTranslator? = null,
) {
    /**
     * [said] may mix English with Telugu, Hindi, Tamil or Kannada, in Latin letters or their own script.
     * It is read into English first; if that finds nothing, the words as said are tried too.
     */
    suspend operator fun invoke(said: String): AskResult {
        val norm = QueryNormalizer.normalize(said)
        // A whole sentence in Telugu (or another script) the word table does not cover: translate it.
        if (norm.needsTranslation && translator != null) {
            when (val t = translator.toEnglish(said)) {
                is QueryTranslator.Result.English -> {
                    val english = QueryNormalizer.normalize(t.text).english.ifBlank { t.text }
                    val r = ask(english)
                    if (r.answer !is Answer.NotFound || !norm.changed) return r.copy(understood = english)
                }
                is QueryTranslator.Result.NeedsPack -> {
                    val r = if (norm.changed) ask(norm.english).copy(understood = norm.english) else ask(said)
                    return r.copy(needsLanguagePack = t.language)
                }
                QueryTranslator.Result.Unavailable -> Unit
            }
        }
        if (!norm.changed) return ask(said)
        val english = ask(norm.english).copy(understood = norm.english)
        if (english.answer !is Answer.NotFound) return english
        val asSaid = ask(said)
        return if (asSaid.answer is Answer.NotFound) english else asSaid.copy(understood = null)
    }

    private suspend fun ask(asked: String): AskResult {
        val started = nowMs()
        val me = profile()
        val topic = FollowUp.topic(asked)
        val (result, resolved) = answer(asked, started, me)
        // Several people or accounts: ask which, or use the one picked before. Unknown "chinnanna": ask who.
        var a = FollowUp.apply(result.answer, asked, topic, me, resolved)
        if (a is Answer.NotFound || a is Answer.Mentions) {
            FollowUp.unknownPerson(asked, me) { term -> result.hits.any { h -> h.item.kind == ItemKind.CONTACT && h.item.title.contains(term, ignoreCase = true) } }
                ?.let { a = Answer.WhoIs(it, "Who is $it?") }
        }
        return result.copy(answer = a, topic = topic, tip = result.tip.takeIf { a !is Answer.WhoIs })
    }

    /** The answer, and the question with names put in for "my", "my wife" and taught words. */
    private suspend fun answer(asked: String, started: Long, me: Profile): Pair<AskResult, String> {
        var resolved = asked
        val r = answerFor(asked, started, me) { resolved = it }
        return r to resolved
    }

    private suspend fun answerFor(asked: String, started: Long, me: Profile, onResolved: (String) -> Unit): AskResult {
        // "When is my electricity bill due?": the latest bill per biller and account, paid or not.
        if (BillTracker.asks(asked)) {
            val bills = BillTracker.all(repository.ofKind(ItemKind.BILL, MAX_OFFERS) + repository.ofKind(ItemKind.RECEIPT, MAX_OFFERS), today())
            BillTracker.answer(asked, bills)?.let { return AskResult(it, emptyList(), nowMs() - started, AnswerEngineKind.FAST_PATH) }
        }
        // "Any Swiggy coupons?", "offers expiring this week": from the offers list, not a search.
        if (OfferTracker.asks(asked)) {
            val offers = OfferTracker.all(repository.ofKind(ItemKind.OFFER, MAX_OFFERS), today(), dismissedOffers())
            if (offers.isNotEmpty()) return AskResult(OfferTracker.answer(asked, offers), emptyList(), nowMs() - started, AnswerEngineKind.FAST_PATH)
        }
        // "My PAN", "my wife's Aadhaar": put the names from About you in their place.
        val rewrite = if (FastPathAnswerer.isPersonQuestion(asked) || me.aliases.keys.any { asked.contains(it, ignoreCase = true) }) PeopleInQuestion.rewrite(asked, me) else null
        val question = rewrite?.query ?: asked
        onResolved(question)
        val tip = PeopleInQuestion.TIP.takeIf { rewrite?.missingProfile == true }
        val vector = embedder.embed(question)
        val ranked = ranker.rank(repository.candidates(question), vector, question, limit = MAX_HITS)
        // A card's text is short, so long documents naming the person can push it out of the top hits:
        // for card questions every saved card is looked at too.
        val hits = if (rewrite == null) ranked else {
            val seen = ranked.mapTo(HashSet()) { it.item.id }
            val cards = repository.ofKind(ItemKind.ID, MAX_CARDS).filter { it.id !in seen }
            ranked + ranker.rank(cards, vector, question, limit = cards.size)
        }
        val fast = fastPath.answer(question, hits).let { if (it is Answer.Best && it.ambiguous) pickWithModel(question, it) else it }
        val needsModel = fast is Answer.Exact && !fast.direct
        if (!needsModel || slm == null || !slm.isAvailable) {
            return AskResult(fast, hits, nowMs() - started, AnswerEngineKind.FAST_PATH, tip)
        }
        val context = hits.take(MAX_CONTEXT_ITEMS).map { it.item }
        val text = try {
            // What the user taught, as short notes, so the model reads "chinnanna" the way this family does.
            val notes = me.aliases.entries.take(MAX_NOTES).joinToString(" ") { (k, v) -> "Note: \"$k\" means ${v.removePrefix(PeopleInQuestion.RELATION_PREFIX)}." }
            slm.answer(if (notes.isEmpty()) question else "$question\n$notes", context).fold(StringBuilder()) { sb, token -> sb.append(token) }.toString().trim()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "" // A model that fails mid-answer must not take the app down; the fast path still has the closest match.
        }
        val answer = if (text.isEmpty()) fast else Answer.Generated(text, context)
        val engine = when (slm.backend) {
            LlmBackend.NPU -> AnswerEngineKind.SLM_NPU
            LlmBackend.GPU -> AnswerEngineKind.SLM_GPU
            else -> AnswerEngineKind.SLM_CPU
        }
        return AskResult(answer, hits, nowMs() - started, if (text.isEmpty()) AnswerEngineKind.FAST_PATH else engine, tip)
    }

    /**
     * Two equally good candidates for a person's number: if a model is already in memory, let it
     * pick by index. Anything but a valid index, or a slow reply, keeps the ranker's order.
     */
    private suspend fun pickWithModel(question: String, best: Answer.Best): Answer.Best {
        if (slm == null || !slm.isLoaded) return best
        val all = listOf(best.best) + best.others
        val prompt = BuildPrompt.choice(question, all.map { "${it.value} (${it.sentence}) from ${it.item.title}: ${snippet(it)}" })
        val reply = try {
            withTimeoutOrNull(PICK_TIMEOUT_MS) { slm.complete(prompt).fold(StringBuilder()) { sb, t -> sb.append(t) }.toString() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val index = reply?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() }?.minus(1) ?: return best
        if (index !in all.indices) return best
        return Answer.Best(all[index], all.filterIndexed { i, _ -> i != index }, ambiguous = false)
    }

    private fun snippet(a: Answer.Exact): String {
        val text = a.item.text
        val at = text.indexOf(a.value).coerceAtLeast(0)
        return text.substring((at - 60).coerceAtLeast(0), (at + 60).coerceAtMost(text.length)).replace('\n', ' ')
    }

    private companion object {
        const val PICK_TIMEOUT_MS = 1_500L
        const val MAX_CONTEXT_ITEMS = 3
        /** High enough to list every ticket or payment a person is likely to ask about at once. */
        const val MAX_HITS = 50
        const val MAX_CARDS = 500
        const val MAX_OFFERS = 2000
        const val MAX_NOTES = 10
    }
}
