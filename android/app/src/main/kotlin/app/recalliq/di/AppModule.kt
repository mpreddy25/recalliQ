package app.recalliq.di

import android.content.Context
import app.recalliq.ai.DeviceProfile
import app.recalliq.ai.LiteRtLmAnswerEngine
import app.recalliq.ai.ModelStore
import app.recalliq.data.db.DatabaseFactory
import app.recalliq.data.db.RecallDatabase
import app.recalliq.data.files.FileIndexer
import app.recalliq.data.files.ImageParser
import app.recalliq.data.files.OfficeParser
import app.recalliq.data.files.PdfParser
import app.recalliq.data.files.PlainTextParser
import app.recalliq.data.files.SharedStorageConnector
import app.recalliq.data.ocr.MlKitOcrEngine
import app.recalliq.data.privacy.NetworkProof
import app.recalliq.data.repository.RoomMemoryRepository
import app.recalliq.data.security.DatabaseKeyProvider
import app.recalliq.data.seed.SampleSeeder
import app.recalliq.domain.extract.RuleBasedFactExtractor
import app.recalliq.domain.port.AnswerEngine
import app.recalliq.domain.port.Embedder
import app.recalliq.domain.port.FactExtractor
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.ProfileStore
import app.recalliq.data.security.EncryptedProfileStore
import app.recalliq.domain.port.DocumentParser
import app.recalliq.data.sources.TextSources
import app.recalliq.domain.answer.PeopleInQuestion
import app.recalliq.domain.port.OcrEngine
import app.recalliq.domain.search.ConceptHashEmbedder
import app.recalliq.domain.usecase.AskQuestionUseCase
import app.recalliq.domain.usecase.IngestItemUseCase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** The one place that chooses engines. Swap an implementation here; nothing else changes. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): RecallDatabase =
        DatabaseFactory.create(context, DatabaseKeyProvider(context))

    @Provides @Singleton
    fun repository(db: RecallDatabase): MemoryRepository = RoomMemoryRepository(db.memoryDao())

    /** Built-in embedder so search works on first launch. EmbeddingGemma is added in phase 4. */
    @Provides @Singleton
    fun embedder(): Embedder = ConceptHashEmbedder()

    @Provides @Singleton
    fun extractor(): FactExtractor = RuleBasedFactExtractor()

    @Provides @Singleton
    fun mlKitOcr(@ApplicationContext context: Context): MlKitOcrEngine = MlKitOcrEngine(context)

    @Provides @Singleton
    fun ocr(engine: MlKitOcrEngine): OcrEngine = engine

    @Provides @Singleton
    fun parsers(ocr: MlKitOcrEngine): List<@JvmSuppressWildcards DocumentParser> =
        listOf(ImageParser(ocr), PdfParser(ocr), PlainTextParser(), OfficeParser())

    @Provides @Singleton
    fun fileIndexer(
        @ApplicationContext context: Context, db: RecallDatabase, repository: MemoryRepository, ingest: IngestItemUseCase,
        parsers: List<@JvmSuppressWildcards DocumentParser>,
    ): FileIndexer = FileIndexer(context, SharedStorageConnector(context), parsers, ingest, repository, db.scannedFileDao())

    @Provides @Singleton
    fun deviceProfile(@ApplicationContext context: Context): DeviceProfile = DeviceProfile.detect(context)

    @Provides @Singleton
    fun modelStore(@ApplicationContext context: Context, profile: DeviceProfile): ModelStore = ModelStore(context, profile)

    @Provides @Singleton
    fun liteRtLm(@ApplicationContext context: Context, profile: DeviceProfile, models: ModelStore): LiteRtLmAnswerEngine =
        LiteRtLmAnswerEngine(context, profile, models)

    /** Without a model (or on the Lite tier) this reports isAvailable = false and the fast path answers. */
    @Provides @Singleton
    fun answerEngine(engine: LiteRtLmAnswerEngine): AnswerEngine = engine

    @Provides @Singleton
    fun ingest(repository: MemoryRepository, embedder: Embedder, extractor: FactExtractor): IngestItemUseCase =
        IngestItemUseCase(repository, embedder, extractor)

    @Provides @Singleton
    fun ask(repository: MemoryRepository, embedder: Embedder, slm: AnswerEngine, profile: ProfileStore, sources: TextSources, offers: app.recalliq.offers.OfferStore, packs: app.recalliq.language.LanguagePacks): AskQuestionUseCase =
        AskQuestionUseCase(repository, embedder, slm = slm, profile = {
            // Family typed in About you first, then relations found in Contacts for the rest.
            val p = profile.load()
            val known = p.family.mapNotNull { PeopleInQuestion.relationOf(it.relation) }.toSet()
            p.copy(family = p.family + sources.familyFromContacts().filter { PeopleInQuestion.relationOf(it.relation) !in known })
        }, dismissedOffers = { offers.dismissed.value }, translator = packs)

    @Provides @Singleton
    fun textSources(@ApplicationContext context: Context, ingest: IngestItemUseCase): TextSources = TextSources(context, ingest)

    @Provides @Singleton
    fun profileStore(@ApplicationContext context: Context): ProfileStore = EncryptedProfileStore(context)

    @Provides @Singleton
    fun seeder(@ApplicationContext context: Context, repository: MemoryRepository, ingest: IngestItemUseCase): SampleSeeder =
        SampleSeeder(context, repository, ingest)

    @Provides @Singleton
    fun networkProof(): NetworkProof = NetworkProof()
}
