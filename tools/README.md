# Audio files

`make_audio.py` makes the mp3 files that Learn plays, with Google Cloud Text-to-Speech (WaveNet voices).
Greek is the exception: `make_audio_elevenlabs.py` makes it with ElevenLabs, from the `ipa` fields (see below).
Both need Python 3 and PyYAML (`pip install pyyaml`).

## Setup (once)

1. Sign in at https://console.cloud.google.com and create a project.
2. Add a billing account to it. Google asks for one even when you stay within the free monthly characters.
3. Enable the **Cloud Text-to-Speech API** (APIs & Services → Library).
4. Create an API key (APIs & Services → Credentials → Create credentials → API key). Restrict it to the
   Cloud Text-to-Speech API.
5. Put the key in your shell, never in the repo:

   ```sh
   export GOOGLE_TTS_API_KEY=...   # e.g. in ~/.zshrc
   ```

Optional: set a budget alert at €1 under Billing → Budgets & alerts.

## Use

```sh
python3 tools/make_audio.py --dry-run                     # list what it would make, and the characters
python3 tools/make_audio.py --unit la-woorden-2a          # one unit
python3 tools/make_audio.py                               # everything
python3 tools/make_audio.py --list-voices it-IT           # the voices for a locale
python3 tools/make_audio.py --voice la=it-IT-Wavenet-F --unit la-woorden-2a   # try another voice
```

The files go to `Resources/<language>/audio/<unit id>/`. Copy the language folders, with their `audio`
folders, to the word folder on the phone.

## Greek (ElevenLabs)

The Greek entries and examples have an `ipa` field: reconstructed Attic pronunciation, without slashes
(`φ θ χ` as `pʰ tʰ kʰ`, `ζ` as `zd`, `η` as `ɛː`, `ω` as `ɔː`, `ει` as `eː`, `ου` as `uː`, `υ` as `y`, `ː` for long vowels, `ˈ` before
every accented syllable, iota subscript silent). `make_audio_elevenlabs.py` sends it to `eleven_v4` between slashes and
writes the same file names as `make_audio.py`, replacing files that `make_audio.py` made, so there is one version of
each. The voice and settings are the constants at the top of the script.

```sh
export ELEVENLABS_API_KEY=...                                       # never in the repo
python3 tools/make_audio_elevenlabs.py --dry-run                    # what it would make, and the characters
python3 tools/make_audio_elevenlabs.py --say "ˈhippos" --takes 3    # test takes into tools/voice-tests/
python3 tools/make_audio_elevenlabs.py --unit el-woorden-2          # one unit
python3 tools/make_audio_elevenlabs.py                              # everything
```
