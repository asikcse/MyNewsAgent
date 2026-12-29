# MyNewsAgent

A personal news agent for Android. It reads the sites you choose, matches articles to your interests on the phone, and links to the original.

- [`news-agent-app`](news-agent-app/README.md): the Android app, with build instructions
- [`news-agent-ml`](news-agent-ml/API.md): the on-device matching and summary library

Keep the two folders side by side, because the app includes the library by relative path.

The release signing key is not in this repository. Without it, the release build is unsigned; use `gradle :app:assembleDebug` for a build you can install.
