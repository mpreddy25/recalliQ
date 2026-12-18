package app.recalliq

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.recalliq.domain.extract.PaymentCards
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.ProfileStore
import app.recalliq.domain.text.Terms
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Debug builds only. `adb shell am broadcast -n app.recalliq/.DiagnosticsReceiver` logs COUNTS about
 * how cards were read, never names, numbers or text, so a problem can be told apart from missing data.
 */
@AndroidEntryPoint
class DiagnosticsReceiver : BroadcastReceiver() {
    @Inject lateinit var repository: MemoryRepository
    @Inject lateinit var profiles: ProfileStore
    @Inject lateinit var ask: app.recalliq.domain.usecase.AskQuestionUseCase

    override fun onReceive(context: Context, intent: Intent) {
        ctx = context
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try { intent0 = intent; run() } catch (e: Exception) { Log.w(TAG, "failed: ${e.javaClass.simpleName}") } finally { pending.finish() }
        }
    }

    private suspend fun run() {
        val profile = profiles.load()
        val owner = Terms.words(profile.name)
        val family = profile.family.map { Terms.words(it.name) }
        fun matches(holder: String?, who: List<String>): String {
            if (holder == null) return "noHolder"
            val words = Terms.words(holder)
            val hit = who.count { p -> words.any { Terms.similar(p, it) || Terms.similar(it, p) } }
            return when {
                who.isEmpty() -> "noProfile"
                hit == who.size -> "full"
                hit > 0 && words.any { Terms.similar(who.first(), it) } -> "givenName"
                hit > 0 -> "surnameOnly"
                else -> "other"
            }
        }
        val counts = sortedMapOf<String, Int>()
        fun add(key: String) { counts[key] = (counts[key] ?: 0) + 1 }
        val panMarks = Regex("""income tax department|आयकर विभाग|permanent account number|e-?pan""", RegexOption.IGNORE_CASE)
        val cardMarks = Regex("""valid\s*thru|good\s*thru|\bvisa\b|master\s?card|rupay""", RegexOption.IGNORE_CASE)
        Log.i(TAG, "profile name words=${owner.size} family=${profile.family.size}")
        if (intent0?.getBooleanExtra("open", false) == true) { openCheck(); return }
        if (intent0?.getBooleanExtra("quick", false) == true) { quick(); return }
        if (intent0?.getBooleanExtra("voice", false) == true) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                app.recalliq.ui.ask.Voice(ctx).report { installed, supported ->
                    Log.i(TAG, "speech onDevice=${android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)} installed=$installed supportedOffline=${supported.filter { it.endsWith("-IN") || it.length == 2 }}")
                }
            }
            for (q in listOf("naa current bill eppudu kattali", "mera aadhar number kya hai", "naa bharya phone number", "నా పాన్ కార్డ్ నంబర్", "నా స్నేహితుని పెళ్ళి ఆహ్వానం ఎక్కడ ఉంది")) {
                val r = ask(q)
                Log.i(TAG, "mixed answer=${r.answer.javaClass.simpleName} understood=${r.understood != null} needsPack=${r.needsLanguagePack != null}")
            }
            kotlinx.coroutines.delay(3000)
            return
        }
        val offers = app.recalliq.domain.answer.OfferTracker.all(repository.ofKind(ItemKind.OFFER, 2000), java.time.LocalDate.now())
        val bills = app.recalliq.domain.answer.BillTracker.all(repository.ofKind(ItemKind.BILL, 2000) + repository.ofKind(ItemKind.RECEIPT, 2000), java.time.LocalDate.now())
        Log.i(TAG, "bills merged=${bills.size} byStatus=${bills.groupingBy { it.status }.eachCount()} byType=${bills.groupingBy { it.category }.eachCount()} bySource=${bills.groupingBy { it.item.source }.eachCount()}")
        Log.i(TAG, "offersByCategory=${offers.groupingBy { it.category }.eachCount()}")
        Log.i(TAG, "offers items=${repository.ofKind(ItemKind.OFFER, 2000).size} merged=${offers.size} active=${offers.count { it.active }} withCode=${offers.count { it.code != null }} withDate=${offers.count { it.validTill != null }} bySource=${offers.groupingBy { it.item.source }.eachCount()}")
        for (id in repository.ids()) {
            val item = repository.get(id) ?: continue
            val pan = item.facts.filter { it.key == "pan" }
            if (pan.isNotEmpty()) {
                add("panFact in=${if (item.kind == ItemKind.ID) item.title else item.kind.name} owner=${pan.map { matches(it.holder, owner) }.maxOf { it }}")
                if (family.isNotEmpty()) add("panFact in=${item.title.takeIf { item.kind == ItemKind.ID } ?: item.kind.name} family=${pan.map { f -> family.map { matches(f.holder, it) }.firstOrNull { it == "full" } ?: "no" }.first()}")
            }
            if (panMarks.containsMatchIn(item.text) && item.title != "PAN card") {
                add("panLikeNotPanCard kind=${item.kind} source=${item.source} maskedPan=${Regex("""XXXXX\d{4}[A-Z]""").containsMatchIn(item.text)} rawPanPattern=${Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""").containsMatchIn(item.text)}")
            }
            val last4 = item.facts.filter { it.key == PaymentCards.LAST4 }
            if (last4.isNotEmpty()) add("cardLast4 in=${if (item.kind == ItemKind.ID) "cardPhoto" else item.kind.name} source=${item.source} expiry=${item.facts.any { it.key == PaymentCards.EXPIRY }}")
            if (cardMarks.containsMatchIn(item.text) && item.kind != ItemKind.ID) {
                add("cardWordsNotCard source=${item.source} maskedCard=${item.text.contains("XXXX XXXX XXXX")} digitGroups=${Regex("""\b\d{4}[ -]\d{4}[ -]\d{4}[ -]\d{4}\b""").containsMatchIn(item.text)}")
            }
        }
        // Each PAN card and health card: which of your name's words its holder and its text carry (1 = yes), never the words.
        val groups = HashMap<String, Int>()
        for (id in repository.ids()) {
            val item = repository.get(id) ?: continue
            if (item.title != "PAN card" && item.title != "Health card") continue
            fun mask(words: List<String>) = owner.joinToString("") { p -> if (words.any { Terms.similar(p, it) || Terms.similar(it, p) }) "1" else "0" }
            val pan = item.facts.firstOrNull { it.key == "pan" }
            val group = pan?.let { groups.getOrPut(it.value) { groups.size + 1 } }
            val holder = item.facts.firstOrNull { it.key == "person" }?.value
            val rel = item.facts.filter { it.key == "relative" }.flatMap { Terms.words(it.value) }
            val lines = item.text.split('\n').size
            Log.i(TAG, "${item.title} source=${item.source} panGroup=$group holderWords=${holder?.let { Terms.words(it).size }} holderMask=${holder?.let { mask(Terms.words(it)) }} " +
                "textMask=${mask(Terms.words(app.recalliq.domain.extract.DocumentTypes.holderText(item.text)))} relativeMask=${mask(rel)} lines=$lines " +
                "nameLabel=${Regex("(?im)^.{0,12}name").containsMatchIn(item.text)} dobLine=${app.recalliq.domain.extract.DocumentTypes.CARD_DETAILS.containsMatchIn(item.text)}")
        }
        counts.forEach { (k, v) -> Log.i(TAG, "$k: $v") }
        // What the real questions answer: types and which PAN group, never values.
        for (q in listOf("my pan card", "my pan number", "my credit card details")) {
            val r = ask(q)
            fun d(e: app.recalliq.domain.model.Answer.Exact) = "${if (e.item.kind == ItemKind.ID) e.item.title else e.item.kind.name}/${e.item.source}" +
                (groups[e.value]?.let { "#g$it" } ?: "") + " label=${e.label}"
            val a = r.answer
            Log.i(TAG, "Q[$q] tip=${r.tip != null} -> " + when (a) {
                is app.recalliq.domain.model.Answer.Best -> "Best ${d(a.best)} others=${a.others.map(::d)} ambiguous=${a.ambiguous}"
                is app.recalliq.domain.model.Answer.Several -> "Several ${a.answers.map(::d)}"
                is app.recalliq.domain.model.Answer.Exact -> "Exact ${d(a)}"
                is app.recalliq.domain.model.Answer.Mentions -> "Mentions n=${a.items.size} titled=${a.title != null}"
                else -> a.javaClass.simpleName
            })
            Log.i(TAG, "Q[$q] hits=${r.hits.size} panCardsInHits=${r.hits.count { it.item.title == "PAN card" }} g11InHits=${r.hits.count { h -> h.item.facts.any { groups[it.value] == 11 } }}")
        }
        Log.i(TAG, "done")
    }

    private suspend fun quick() {
        val contacts = repository.ofKind(ItemKind.CONTACT, 5000)
        Log.i(TAG, "contactItems=${contacts.size} fromContacts=${contacts.count { it.source == app.recalliq.domain.model.SourceKind.CONTACT }} withTitle=${contacts.count { it.title.isNotBlank() }} startingWithA=${contacts.count { c -> c.title.split(' ').any { it.startsWith("a", true) } }}")
        val offers = app.recalliq.domain.answer.OfferTracker.all(repository.ofKind(ItemKind.OFFER, 2000), java.time.LocalDate.now())
        Log.i(TAG, "offers merged=${offers.size} active=${offers.count { it.active }} byCategory=${offers.groupingBy { it.category }.eachCount()} bySource=${offers.groupingBy { it.item.source }.eachCount()}")
        val bills = app.recalliq.domain.answer.BillTracker.all(repository.ofKind(ItemKind.BILL, 2000) + repository.ofKind(ItemKind.RECEIPT, 2000), java.time.LocalDate.now())
        Log.i(TAG, "bills merged=${bills.size} byStatus=${bills.groupingBy { it.status }.eachCount()} byType=${bills.groupingBy { it.category }.eachCount()} bySource=${bills.groupingBy { it.item.source }.eachCount()}")
        Log.i(TAG, "done")
    }

    private var intent0: Intent? = null
    private lateinit var ctx: Context

    /** Per file type: is the file there, inside shared storage, with a type and an app to open it. Counts only. */
    private suspend fun openCheck() {
        val counts = sortedMapOf<String, Int>()
        val root = android.os.Environment.getExternalStorageDirectory().canonicalPath
        for (id in repository.ids()) {
            val item = repository.get(id) ?: continue
            val uri = item.sourceUri ?: continue
            if (!uri.startsWith("file://")) { counts["nonfile ${uri.substringBefore(':')}"] = (counts["nonfile ${uri.substringBefore(':')}"] ?: 0) + 1; continue }
            val f = java.io.File(android.net.Uri.parse(uri).path ?: continue)
            val ext = f.extension.lowercase()
            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            val inside = f.canonicalPath.startsWith(root)
            val viewer = mime?.let { ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse("content://x/y.$ext"), it), 0).isNotEmpty() }
            val k = "$ext exists=${f.exists()} inside=$inside mime=${mime != null} viewer=$viewer"
            counts[k] = (counts[k] ?: 0) + 1
        }
        counts.forEach { (k, v) -> Log.i(TAG, "open $k: $v") }
        Log.i(TAG, "done")
    }

    private companion object { const val TAG = "RecalliqDiag" }
}
