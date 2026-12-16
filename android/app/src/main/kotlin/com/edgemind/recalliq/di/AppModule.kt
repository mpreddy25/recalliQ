package com.edgemind.recalliq.di

import android.content.Context
import com.edgemind.recalliq.ai.NoModelAnswerEngine
import com.edgemind.recalliq.data.db.DatabaseFactory
import com.edgemind.recalliq.data.db.RecallDatabase
import com.edgemind.recalliq.data.ocr.MlKitOcrEngine
import com.edgemind.recalliq.data.privacy.NetworkProof
import com.edgemind.recalliq.data.repository.RoomMemoryRepository
import com.edgemind.recalliq.data.security.DatabaseKeyProvider
import com.edgemind.recalliq.data.seed.SampleSeeder
import com.edgemind.recalliq.domain.extract.RuleBasedFactExtractor
import com.edgemind.recalliq.domain.port.AnswerEngine
import com.edgemind.recalliq.domain.port.Embedder
import com.edgemind.recalliq.domain.port.FactExtractor
import com.edgemind.recalliq.domain.port.MemoryRepository
import com.edgemind.recalliq.domain.port.OcrEngine
import com.edgemind.recalliq.domain.search.ConceptHashEmbedder
import com.edgemind.recalliq.domain.usecase.AskQuestionUseCase
import com.edgemind.recalliq.domain.usecase.IngestItemUseCase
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

    /** Built-in embedder so search works on first launch. EmbeddingGemma is wired on Day 4. */
    @Provides @Singleton
    fun embedder(): Embedder = ConceptHashEmbedder()

    @Provides @Singleton
    fun extractor(): FactExtractor = RuleBasedFactExtractor()

    @Provides @Singleton
    fun ocr(@ApplicationContext context: Context): OcrEngine = MlKitOcrEngine(context)

    @Provides @Singleton
    fun answerEngine(): AnswerEngine = NoModelAnswerEngine()

    @Provides @Singleton
    fun ingest(repository: MemoryRepository, embedder: Embedder, extractor: FactExtractor): IngestItemUseCase =
        IngestItemUseCase(repository, embedder, extractor)

    @Provides @Singleton
    fun ask(repository: MemoryRepository, embedder: Embedder, slm: AnswerEngine): AskQuestionUseCase =
        AskQuestionUseCase(repository, embedder, slm = slm)

    @Provides @Singleton
    fun seeder(@ApplicationContext context: Context, repository: MemoryRepository, ingest: IngestItemUseCase): SampleSeeder =
        SampleSeeder(context, repository, ingest)

    @Provides @Singleton
    fun networkProof(@ApplicationContext context: Context): NetworkProof = NetworkProof(context)
}
