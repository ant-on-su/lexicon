# Lexicon

Lightweight and simple exercise tool for learning words in a foreign language.

## Commands

```sh
./gradlew assembleDebug              # build debug APK
./gradlew installDebug               # install on connected device/emulator
./gradlew lintDebug
./gradlew testDebugUnitTest
./gradlew connectedDebugAndroidTest  # needs a device/emulator
```

After making changes, build and run lint and unit tests before calling a task done. Fix compile errors before moving on.

- `JAVA_HOME` is not set in the shell: prefix with `JAVA_HOME=/var/lib/snapd/snap/android-studio/current/jbr`, or use the IDE's Gradle build tool.
- Use the SDK's `~/Android/Sdk/platform-tools/adb`; a different `/usr/bin/adb` is also installed and can make devices go offline.
- Emulator AVD: `Medium_Phone_API_37.0`. minSdk is 34 (Android 14).

## Code map (`app/src/main/java/com/example/lexicon/`, single flat package)

- `Words.kt`: YAML parsing (snakeyaml-engine) into `Card` / `WordUnit` / `Language`, loading from the user's word folder or else the demo assets (`loadLibrary`), and the ambiguity rule (`meanings()`, `Card.conflictsWith`).
- `Race.kt`: pure race logic (board, refill, card picking). Compose snapshot state, no UI. `PENALTY_MS`, `RaceResult`.
- `Options.kt`: `RaceOptions`, `FeedbackOptions`, `Prefs` (SharedPreferences: options per language, sound/vibration and best times), `bestKey()`.
- `Speech.kt`: Learn's speaker: the word's audio file if there is one, else the phone's text-to-speech (not for Latin and Greek).
- `LearnScreen.kt`: Learn: loading animation, then a pager over every entry of every unit (`WordPager`, shared with the mistakes; holding its counter scrubs through the unit or the mistakes, `Scrub`), a units drawer on the right (`UnitDrawer`, shared with Check); the place is saved in `Prefs.learnAt`.
- `Check.kt`: pure Check logic (`Check`, `Question`): one unit's words in random order, options, hints, mistakes. `CheckScreen.kt`: its UI (`Asking`) and end-of-unit stats.
- `MistakesScreen.kt`: Correct mistakes: the mistaken words (`Language.mistakenWords`) as a grid of cards, Learn's pager over them, and the "Test me" check with its outcome.
- `Feedback.kt`: sound and vibration per `Cue` (countdown, go, correct, mistake, finish, new best). Built-in `Tone`s are synthesized in code (no audio files) and played from static `AudioTrack`s; phone sounds via `RingtoneManager`.
- `Score.kt`: the ranked score (`Scoring`: every constant and the formula `VERSION`), `RaceStats` (a race's numbers, as a map for Firestore and the history file) and `raceStats()`.
- `Ranking.kt`: the leaderboard (`Ranking`: Firebase anonymous sign-in + Firestore `boards/<language folder>/entries/<uid>`, off without `google-services.json`), and `History` (every race's `RaceStats` in `races.jsonl` in the app's files). `LeaderboardScreen.kt`: leaderboard, `ProfileSheet`, `StatsScreen`, `RaceDetails`.
- `MainActivity.kt`: screen navigation as a `Screen` sealed interface in `remember` state, plus `BackHandler`. No nav library, no ViewModel.
- `Screens.kt`: Language (+ general settings sheet: word folder), Mode (+ language settings sheet: Units, then a section per mode), Start, Results. `RaceScreen.kt`: countdown, timer, board UI.
- `Components.kt`: `Chunky` / `ChunkyButton` (press-down button), `FitText` (auto-size text), `Confetti`, `Dissolve` (particles), `shakeOffset`, `formatTime`.
- `ui/theme/`: colours (`Pastels` per language, `Cream`, `Ink`, …) and `LexiconTheme`. Light only, no dynamic colour.
- Tests in `app/src/test/`: `WordsTest`, `RaceTest`, `CheckTest`. They read the demo files and the full lists via `wordFolders` (`File("demo")`, `File("../Resources")`).

## Word data

- The real word lists live in the user's word folder (SAF tree, persisted permission), with a `<language>/words/*.yaml` layout; a new folder is a new language. The repo keeps a copy in `Resources_internal` (not bundled). The folder is read at every start, and unusable files are listed in the general settings.
- `app/demo/<language>/words/demo.yaml` (10 random words each with their phrases, copied from `Resources_internal`) is bundled as assets (`assets.directories.add("demo")` in `app/build.gradle.kts`), with the Latin and Greek mp3s copied to `app/demo/<language>/audio/<demo unit id>/` (`assetAudio`, played via `ASSET_URI`). It's used only while no folder is set or the folder has no usable words.
- Fields: `meta.{id,title,language,translation_language}`, `entries[].{id,term,speak,ipa,audio,translation[],forms{plural,genitive,perfect,gender},translation_forms{plural},card_per_sense,examples[].{text,translation,speak,ipa,audio,source}}`. `form_of` and `tags` are ignored; `ipa` is only for the audio script.
- Audio: `<language>/audio/<unit id>/<entry id>.mp3` and `<entry id>_1.mp3`, … for examples, or the `audio:` path inside `audio/`. Made by `tools/make_audio.py` (Google Cloud TTS, see `tools/README.md`); Latin is spoken only from `speak` respellings (Italian voice). Greek is made only by `tools/make_audio_elevenlabs.py` (ElevenLabs `eleven_v4`, `ELEVENLABS_API_KEY`) from `ipa`: reconstructed Attic, sent between slashes; it replaces files from `make_audio.py` (shared `spoken.json` manifest).

## Race rules (agreed with the user)

- One continuous board: when at least half the pairs are matched, new pairs fill the empty left slots and the right column reshuffles. A round is every `pairs` matches; a race is `pairs × rounds` matches.
- An entry with `card_per_sense: true` is one card with all senses numbered on separate lines ("1. …") when going from the language to Dutch, and one card per sense in reverse. Other entries use only their first translation.
- Never two cards from the same entry, the same term, or with a shared Dutch meaning on the board at once. Meanings: split on `, / ;`, ignore brackets, case, accents and leading `de/het/een`.
- No time penalty. A mistake counts only the left card. Mistaken cards come back (shuffled) once every card is dealt and one pair is left, and again until none is mistaken; the timer runs through these retries (shown as a "Retries" chip after the rounds). The timer only runs while the app is resumed. Least-shown cards are preferred.
- Pairs 5–10 (default 6), rounds 3–10 (default 3). Units are stored as excluded, so new units are on by default. An "All units" tri-state toggle can clear them all; Race! is then disabled until a unit is picked.
- Mistakes are counted per card id and per language over all races (`Prefs.mistakes`, from all units, saved at each miss). "Correct mistakes" (below Race!) shows the number of mistaken words (entries; a word's count is the highest of its cards): pink, or red while some are poorly learned. It opens a screen with the words as cards, most mistakes first; tapping one opens Learn's word card with Previous/Next over the mistaken words only, and back returns to the list. "Test me" runs a Check over them (options from the other mistaken words first, Check's settings, mistakes always counted); at the end, words answered without a mistake or an option-removing hint are cleared (all cards of the entry), clearing all is applauded, and Again tests those left.
- Poorly learned words (3+ mistakes, `POORLY_LEARNED`, from any unit) are added to every race on top of pairs × rounds, spread over it at random; the last round is then shorter. Matched without a mistake, they're cleared. Mistakes never block a race.
- Learn, Check and Race! exist. Learn and Check show all units, whatever the unit selection.

## Leaderboard rules (agreed with the user)

- Firebase Spark plan only: anonymous auth + Firestore, no Cloud Functions, Storage or Google sign-in. No Google Services plugin: `app/build.gradle.kts` reads `app/google-services.json` (git-ignored) into `BuildConfig.FIREBASE_*`; empty means the leaderboard is off. Server rules are in `firestore.rules`. Firebase BOM must stay readable by the project's Kotlin (35.x needs Kotlin 2.4).
- Ranked race: a per-language "Ranked race" switch on Start (`RaceOptions.ranked`, default on). Ranked only with at least `Scoring.MIN_WORDS` (18) distinct cards.
- Score: `cards` = first-time matches (retries left out, so a mistake only costs time), N = distinct cards, L = average 1-based unit position of those cards, time cut to tenths as shown. Every result stores its formula version.
- One entry per player and language: their best ranked race. The app uploads the best local ranked race (current formula, since `Prefs.rankedSince`) whenever it beats the entry online, after a ranked race and when the leaderboard opens, so offline races catch up later.
- Profile (nickname 2–16, one emoji) lives in `Prefs.profile`, copied into each entry; `Prefs.boards` lists the languages with an entry, for renames and deletion. Deleting removes the entries and the anonymous account, keeps the local history and sets `rankedSince`.
- Leaderboard: top 20, own row highlighted (below the top when outside it, last known rank offline); only the own row opens the race details.

## Check rules (agreed with the user)

- One unit at a time, language → Dutch only, every word once in random order. Unit drawer as in Learn. Opening Learn clears `Prefs.checkUnit`, so Check then opens at Learn's unit; otherwise it opens where it was left.
- 3–5 options (`choices`, default 4), one right; wrong ones are random from the unit (other units if too few), never sharing a meaning (`conflictsWith`). A `card_per_sense` card shows all senses, gets at most 3 options, and other multi-sense cards are its preferred wrong ones (avoided for single-sense cards).
- Right: green, grows, the others dissolve, then the next word after 1.8 s (tap it to skip). Wrong: red, shakes, a mistake. Tapping the term speaks it.
- Hint: the first tap shows the first example phrase (without translation; tap to play), each next tap removes a wrong option and is counted; one untapped wrong option always stays. Grammar shows gender and the term's forms, never the Dutch ones.
- Settings per language: add mistakes to `Prefs.mistakes` (default on), repeat mistaken words at the end until right first time (default off).
- End: applause, confetti, "<unit> is learned!", words without mistakes, mistakes per word and hints per word (highest first); Again, Next unit, Done.

## Build gotchas

- AGP 9 has built-in Kotlin. Do not add the `org.jetbrains.kotlin.android` plugin.
- Dependency and plugin versions live only in `gradle/libs.versions.toml`. Compose versions come from the BOM.
- Repositories are declared only in `settings.gradle.kts` (`FAIL_ON_PROJECT_REPOS`).
- The Gradle configuration cache is on; keep custom build logic compatible.

## Principles

- Keep it simple: make the smallest change that works. No new layers, abstractions, DI frameworks or modules until there is a concrete need.
- Ask before adding a dependency.
- Use Compose and Material 3. Hoist state, and add a ViewModel only when state needs one.
- Don't refactor, reformat or rename code unrelated to the task.

## Secrets and git

- API keys go in `local.properties` (git-ignored) and are read via `BuildConfig`. Never hardcode or commit them.
- Don't commit unless asked.