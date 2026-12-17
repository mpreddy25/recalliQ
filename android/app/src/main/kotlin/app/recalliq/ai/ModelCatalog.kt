package app.recalliq.ai

/** A language model the user can download inside the app. The revision is pinned, so size and hash never drift. */
data class CatalogModel(
    val id: String,
    val name: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val minTier: DeviceTier,
) {
    val fileName: String get() = url.substringAfterLast('/')
}

/** LiteRT-LM builds that download without an account (the Gemma 3 builds need a Hugging Face login). Both are Apache 2.0. */
object ModelCatalog {
    private const val BASE = "https://huggingface.co/litert-community"

    val models = listOf(
        CatalogModel(
            id = "qwen3-0.6b",
            name = "Qwen3 0.6B (small)",
            url = "$BASE/Qwen3-0.6B/resolve/8d42ab5f1db14cad987fac57aeb17d070f9e180d/Qwen3-0.6B.litertlm",
            sizeBytes = 613_722_264,
            sha256 = "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108",
            minTier = DeviceTier.STANDARD,
        ),
        CatalogModel(
            id = "gemma-4-e2b",
            name = "Gemma 4 E2B (better answers)",
            url = "$BASE/gemma-4-E2B-it-litert-lm/resolve/ee5aff3ceb300961612fa38b314dd4ff8dfabea0/gemma-4-E2B-it.litertlm",
            sizeBytes = 2_481_831_936,
            sha256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
            minTier = DeviceTier.PLUS,
        ),
    )

    fun forTier(tier: DeviceTier): List<CatalogModel> = models.filter { tier >= it.minTier }

    /** Hugging Face redirects downloads to its CDN under hf.co. Keep in step with network_security_config.xml. */
    fun isAllowedHost(host: String): Boolean = listOf("huggingface.co", "hf.co").any { host == it || host.endsWith(".$it") }
}
