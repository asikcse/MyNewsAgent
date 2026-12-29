# My News Agent (Android)

Reads the sites you approve, matches articles to your interests on the phone, and links to the original.
The product rules are in `../CONTEXT.md`. The matching and summary library is `../news-agent-ml`.

## Build

Needs JDK 17 or later, Gradle 8.14 and the Android SDK (platform 36). Put `sdk.dir=/path/to/sdk` in `local.properties`.

```
gradle :app:assembleRelease        # app/build/outputs/apk/release/app-release.apk
gradle :core:test                  # fetching and extraction, no phone needed
gradle :app:connectedDebugAndroidTest   # database, screens and the matching model, on a phone or emulator
```

- `-PmlDir=...` points at the model library, `-PsigningDir=...` at the signing key. Both default to sibling folders.
- Updates install over an earlier version only when signed with the same key, so keep `../news-agent-signing` safe and private.
- Release builds are 64-bit ARM only. Shrinking is off because it has not been tested with the model runtimes.
- To read every suggested top site for real: `LIVE_SITES=top gradle :core:test --tests "*SitesTest" -i`. Only add a site to `Suggestions.topSites` without a note after it passes.
- To try a real site: `LIVE_SOURCE=https://example.com/news gradle :core:test --tests "*LiveTest" -i`.
- Do not raise ONNX Runtime above 1.28.0: later Android builds report usage to Microsoft.

## Layout

- `core/` plain Kotlin: web client (approved hosts, robots.txt, request spacing), feed and page reading, article extraction.
- `app/agent/` one check from fetch to notification, background scheduling, model download.
- `app/data/` database and settings. `app/ui/` screens.

The web client never sees interests or reading history, and article text never reaches the web client.

"Read original" opens the publisher's page in a browser inside the app. That page is loaded only on a tap and behaves
like any browser, so the publisher can set its own cookies there. Third-party cookies are refused, and the agent never reads that page.
