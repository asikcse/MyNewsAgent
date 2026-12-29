# News agent ML library

Runs entirely on the phone. The library opens no network connection and adds no permissions.

**Keep ONNX Runtime at 1.28.0.** Version 1.29.0 and later add a telemetry provider and the INTERNET permission to every
app that includes them. The version is pinned in `android/build.gradle.kts`; do not override it.

## Include it

In the app's `settings.gradle.kts`, keeping these module names:

```kotlin
include(":core", ":android")
project(":core").projectDir = file("../news-agent-ml/core")
project(":android").projectDir = file("../news-agent-ml/android")
```

then `implementation(project(":android"))`. Needs Kotlin 2.4.21, AGP 8.13.0, compileSdk 36, minSdk 26, and the
`kotlin("jvm")` and `com.android.library` plugins on the root classpath (`apply false`).
Package only 64-bit code, because the language model runtime has no 32-bit build:
`ndk { abiFilters += listOf("arm64-v8a") }` (add `x86_64` for an emulator).
A bare sample app with this library is 113 MB for arm64-v8a.

## Use it

```kotlin
val engine: NewsAgentEngine = NewsAgent.create(context)        // one per app; loads on first use
when (val r = engine.rank(articles, preferences)) {
    is MlResult.Ok -> r.value.ranked                            // sorted; .url, .topic, .score, .whyMatched
    is MlResult.Unavailable -> { /* unranked headlines with Retry */ }
}
engine.summarize(article)   // up to two sentences; top results first; cancellable
engine.details(article)     // up to five points, on demand; EXCERPT_ONLY for excerpts
engine.releaseMemory()      // from onTrimMemory
```

- `TextOrigin.EXTRACTED` means sentences copied from the article. Label it, for example "From the article".
- Matching reads English and Bangla. An interest in either language matches articles in both.
- `SkipReason.UNSUPPORTED_LANGUAGE` is now only for text mostly in other scripts. Show these articles unranked.
- `whyMatched` follows the language of the interest. For Bangla it names the interest: "আপনার আগ্রহের বিষয়: …।"
- Keywords and excluded phrases match whole words. A Bangla word of three letters or more also matches with a common
  ending (বিকাশ in বিকাশের). A phrase is not translated: an English keyword does not match its Bangla spelling.
- `NewsAgent.create(context, cache)` accepts a persistent `EmbeddingCache`, so re-ranking after a restart is quick.

## Get the language model onto the phone (optional)

1. If `NewsAgent.canRunLanguageModel(context)`, offer the download and show `sizeBytes` and `licence`.
2. Download `spec.downloadUrl` over HTTPS, following redirects, to a partial file in `context.filesDir`.
3. Check the size and SHA-256, rename it to `spec.fileName`, then call `engine.setLanguageModel(file)`.
4. Call `setLanguageModel(file)` again at each app start. Pass `null` before deleting the file.

| Model | Download | Peak memory, desktop process | Writes in | Notes |
|---|---|---|---|---|
| `NewsAgent.languageModel`, MiniCPM5 1B | 793 MB | 0.9 GB | English | Default. Clear but sometimes clumsy sentences |
| `NewsAgent.largeLanguageModel`, Gemma 4 E2B | 2.48 GB | 1.5 GB | English, Bangla | Better written and closer to the article |

`ModelSpec.languages` says which languages a model writes in. For other languages, and with no model, summaries and
details are sentences copied from the article. Keep `spec.fileName` as the file's name, because the library uses it to
recognise the model.

For a phone on a cable: `adb push` the file to `/data/local/tmp`, then `adb shell run-as <app id> cp` it into `files/`.

## How it decides

- **Match:** similarity between the topic description and the article's title and first two sentences, minus the average
  similarity to the twelve nearest of 30 everyday news subjects, in the language of the interest. A logistic curve turns this into 0..1, with the cut-off at 0.60.
- **Rank:** the formula in CONTEXT.md. Keywords add points but can never qualify an article alone.
- **Write:** the model lists facts from the article. Every sentence is checked: numbers and names must be in the article,
  most words must be, and negation and "will/may" wording must survive. Failures are dropped, and if nothing is left
  the summary is extracted. These checks catch many errors, not all.

## Measured, and not measured

- Matching, on 62 English and 40 Bangla fictional articles and 10 interests written in both languages for this project:

  | Interest | Article | Precision | Recall |
  |---|---|---|---|
  | English | English | 0.79 | 0.87 |
  | English | Bangla | 0.91 | 0.83 |
  | Bangla | English | 0.83 | 0.81 |
  | Bangla | Bangla | 0.87 | 0.83 |

  The model and cut-off were chosen on these same articles, so expect lower figures on real news.
- First real check, by the app thread on 2026-12-29 with 22 Prothom Alo business articles: Bangla share-market interest
  3 of 3 found, 1 false match; English gold-price interest 2 of 2 found, 1 false match; English share-market interest
  1 of 3 found, 3 false matches. Recommend describing an interest in the language of the site.
- Writing was read by hand on 30 fictional articles (11 Bangla, Gemma only), most of which were also used to choose the prompt.
- **Nothing has run on a phone or emulator.** Speed, memory, battery and heat on Android are unknown.
  The memory limit in `canRunLanguageModel` is an estimate.

## Tests

`gradle :core:test`. Add `-PlanguageModel=/path/to/file.litertlm` to include the language model (needs Java 25 on desktop).
`eval/dataset.py` and `eval/dataset_bn.py` write the evaluation sets.
`tools/build_matching_model.py` rebuilds the packaged matching model.
