package com.offai.app

/** A model the app knows how to download. Files are MediaPipe ".task" bundles from Hugging Face. */
data class CatalogModel(
    val id: String,
    val name: String,
    val description: String,
    val repo: String,
    val fileName: String,
    val sizeBytes: Long,
    /** Gated models need a free Hugging Face account, an accepted licence and a token. */
    val gated: Boolean,
    val maxTokens: Int,
) {
    val url: String get() = "https://huggingface.co/$repo/resolve/main/$fileName?download=true"
    val pageUrl: String get() = "https://huggingface.co/$repo"
}

object ModelCatalog {
    val models = listOf(
        CatalogModel(
            id = "gemma3-1b",
            name = "Gemma 3 · 1B",
            description = "Google's small, fast model. Good for quick chats, notes and simple questions.",
            repo = "litert-community/Gemma3-1B-IT",
            fileName = "Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task",
            sizeBytes = 555_000_000L,
            gated = true,
            maxTokens = 2048,
        ),
        CatalogModel(
            id = "qwen2.5-1.5b",
            name = "Qwen 2.5 · 1.5B",
            description = "No sign-in needed. A good all-rounder and decent at code.",
            repo = "litert-community/Qwen2.5-1.5B-Instruct",
            fileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.task",
            sizeBytes = 1_600_000_000L,
            gated = false,
            maxTokens = 2048,
        ),
        CatalogModel(
            id = "gemma3n-e2b",
            name = "Gemma 3n · E2B",
            description = "Smarter but bigger. Best answers of the three; slower to load.",
            repo = "google/gemma-3n-E2B-it-litert-preview",
            fileName = "gemma-3n-E2B-it-int4.task",
            sizeBytes = 3_140_000_000L,
            gated = true,
            maxTokens = 2048,
        ),
    )

    fun byFile(fileName: String): CatalogModel? = models.firstOrNull { it.fileName == fileName }

    /** Friendly name for any installed file, including ones the user imported. */
    fun displayName(fileName: String): String =
        byFile(fileName)?.name ?: fileName.removeSuffix(".task").removeSuffix(".bin")
}
