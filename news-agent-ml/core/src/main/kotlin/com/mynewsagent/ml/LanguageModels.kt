package com.mynewsagent.ml

/** The language models this library has been tried with. */
object LanguageModels {
    /** The recommended optional download. Provisional: not yet measured on a phone. */
    val standard = ModelSpec(
        id = "minicpm5-1b-int4",
        displayName = "MiniCPM5 1B",
        fileName = "minicpm_wi4b32_wi8_afp32.litertlm",
        // Pinned to one revision so that the checksum stays valid.
        downloadUrl = "https://huggingface.co/litert-community/MiniCPM5-1B/resolve/" +
            "4f39a7a6864dd0cc1ed9361b4ae51e7acd46d86c/minicpm_wi4b32_wi8_afp32.litertlm",
        sizeBytes = 792_619_648,
        sha256 = "ee1b70697ef583c46d26df5772055946d4ca2a9a80b059149bb51f4ab9646863",
        licence = "Apache-2.0",
        languages = setOf("en"),
    )

    /** More careful with facts, but three times the download and more memory. */
    val large = ModelSpec(
        id = "gemma-4-e2b",
        displayName = "Gemma 4 E2B",
        fileName = "gemma-4-E2B-it.litertlm",
        downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm",
        sizeBytes = 2_481_831_936,
        sha256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
        licence = "Apache-2.0",
        languages = setOf("en", "bn"),
    )

    val all = listOf(standard, large)
}
