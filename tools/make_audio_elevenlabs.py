#!/usr/bin/env python3
"""Makes an mp3 per Attic Greek word and example phrase with ElevenLabs, from IPA.

Greek audio is made only here: make_audio.py (Google Cloud Text-to-Speech, respellings) skips Greek. eleven_v4 reads IPA
written between slashes, such as /ˈhippos/ (it has no SSML phoneme tags). ElevenLabs advises stress marks (ˈ ˌ) on
words of more than one syllable, and testing: results vary per voice and per phrase.

Reads <folder>/<language>/words/*.yaml where meta.language is el, and writes <folder>/<language>/audio/<unit id>/<entry
id>.mp3 for the word and <entry id>_1.mp3, _2.mp3, ... for its examples, or the `audio:` path of the entry or example
when set: the names the app plays, so there is one file per word or example. The spoken text is the `ipa` field of the
entry or example, without slashes (they are added, see --slashes). Entries without `ipa` are listed and skipped:

  - term: ἵππος
    ipa: ˈhippos
    examples:
      - text: ...
        ipa: ...

What it made is tracked in <language>/audio/spoken.json, the manifest make_audio.py writes too. A file that exists is
replaced when make_audio.py made it, or when this script made it and its text or settings have changed since; a file
that is in no manifest is kept, unless --overwrite.

Settings: the constants below are the defaults, each has a command line option. A setting that is None is not sent, so
ElevenLabs uses the voice's own. (If you set only one of stability and similarity, ElevenLabs may fill the other with
its default instead of the voice's value: set both when in doubt.)

Setup: pip install pyyaml (only for the word files). Then:
  export ELEVENLABS_API_KEY=...                  # never commit it
  python3 tools/make_audio_elevenlabs.py --list-voices dutch      # voice ids and names; the search matches labels too
  python3 tools/make_audio_elevenlabs.py --say "ˈhippos" --voice Daan --takes 3 --stability 0.4 --similarity 0.8
  python3 tools/make_audio_elevenlabs.py --say "ˈhippos" --dry-run   # the request, nothing is sent or billed
  python3 tools/make_audio_elevenlabs.py --dry-run                    # what it would make, and the characters it would send
  python3 tools/make_audio_elevenlabs.py --voice Daan --stability 0.4 --similarity 0.8 --limit 5
  python3 tools/make_audio_elevenlabs.py --voice <voice id> --model eleven_v4 --language-code nl --unit el-woorden-2

--say makes tests into voice-tests/: one mp3 per take, named after the text, model, language, voice and settings, and
voice-tests/log.jsonl with the text sent for each, so that you can compare by ear and trace what you heard.
"""

import argparse
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

API = "https://api.elevenlabs.io/"
KEY_VARIABLE = "ELEVENLABS_API_KEY"
GREEK = "el"  # meta.language of the word files this script reads
MANIFEST = "spoken.json"  # shared with make_audio.py, whose entries have a "voice" instead of "settings"
RETRIES = 4  # for 429 (too many requests, or too many at once) and 5xx

# ---- The settings you will want to change; each can also be given on the command line. ----
MODEL_ID = "eleven_v4"       # "eleven_v4_turbo" is the low-latency variant
LANGUAGE_CODE = "nl"         # ISO 639-1; biases how the IPA is read. None leaves it out
VOICE = "G9lzzm05bGAXnuymdcqF"                 # a voice id, or the name of a voice in your account (see --list-voices)
STABILITY = 0.80             # 0..1, lower is more varied. None: the voice's own
SIMILARITY = 0.75            # 0..1, adherence to the voice (API field similarity_boost). None: the voice's own
STYLE = None                 # 0..1; there is no style control in eleven_v4
SPEED = None                 # 0.7..1.2; there is no speed control in eleven_v4
SPEAKER_BOOST = None         # True or False
SEED = None                  # 0..4294967295; best-effort repeatability
NORMALIZATION = None         # "auto", "on" or "off", ElevenLabs' text normalization; None: not sent (its default, auto)
OUTPUT_FORMAT = "mp3_44100_128"
SLASHES = "phrase"             # how the IPA is put between slashes: "word", "phrase" or "none"
# mp3 only, because the files are .mp3; mp3_44100_192 needs the Creator plan or higher
MP3_FORMATS = ["mp3_22050_32", "mp3_24000_48", "mp3_44100_32", "mp3_44100_64", "mp3_44100_96", "mp3_44100_128",
               "mp3_44100_192"]

# Left and right of a word in the text, not part of the IPA: kept outside the slashes.
PUNCTUATION = ",.;!?·…\"«»()—–"


def with_slashes(ipa, mode):
    """The IPA between slashes: each word (/a/ /b/), the whole phrase (/a b/) or as it is (mode none).
    IPA that already has a slash is left alone, so that you can mix IPA and ordinary text yourself."""
    ipa = ipa.strip()
    if mode == "none" or "/" in ipa:
        return ipa

    def wrap(text):
        core = text.strip(PUNCTUATION)
        if not core:
            return text
        start = len(text) - len(text.lstrip(PUNCTUATION))
        return f"{text[:start]}/{core}/{text[start + len(core):]}"

    return wrap(ipa) if mode == "phrase" else " ".join(wrap(word) for word in ipa.split())


def clips(root, units):
    """(language folder, path inside the audio folder, IPA or None, label) for every Greek word and example."""
    import yaml  # here, so that --say and --list-voices work without it

    for lang in sorted(p for p in root.iterdir() if (p / "words").is_dir()):
        for file in sorted((lang / "words").glob("*.y*ml")):
            data = yaml.safe_load(file.read_text("utf-8")) or {}
            meta = data.get("meta") or {}
            unit = str(meta.get("id") or file.stem)
            if meta.get("language") != GREEK or (units and unit not in units):
                continue
            for entry in data.get("entries") or []:
                if not isinstance(entry, dict) or entry.get("term") is None:
                    continue
                term = str(entry["term"])
                entry_id = str(entry.get("id") or term)
                yield lang, str(entry.get("audio") or f"{unit}/{entry_id}.mp3"), entry.get("ipa"), f"{unit}: {term}"
                for i, example in enumerate(entry.get("examples") or [], 1):
                    if not isinstance(example, dict) or example.get("text") is None:
                        continue
                    text = str(example["text"])
                    yield (lang, str(example.get("audio") or f"{unit}/{entry_id}_{i}.mp3"), example.get("ipa"),
                           f"{unit}: {text}")


def error_message(e):
    raw = e.read().decode(errors="replace")
    try:
        detail = json.loads(raw).get("detail")
        if isinstance(detail, dict):
            detail = detail.get("message") or detail
        raw = detail if isinstance(detail, str) else json.dumps(detail, ensure_ascii=False)
    except (ValueError, AttributeError):
        pass
    hint = " (check " + KEY_VARIABLE + ")" if e.code == 401 else ""
    return f"ElevenLabs said {e.code}{hint}: {raw[:500]}"


def retry_wait(e, attempt):
    try:
        return min(float(e.headers.get("Retry-After")), 60)
    except (TypeError, ValueError):
        return 2.0 ** attempt


def request(key, method, path, body=None):
    """The bytes of the reply. 429 and 5xx are tried again a few times; other errors stop the script."""
    data = json.dumps(body).encode() if body is not None else None
    headers = {"xi-api-key": key}
    if data is not None:
        headers["Content-Type"] = "application/json"
    for attempt in range(1, RETRIES + 1):
        try:
            with urllib.request.urlopen(urllib.request.Request(API + path, data, headers, method=method),
                                        timeout=120) as response:
                return response.read()
        except urllib.error.HTTPError as e:
            if (e.code == 429 or e.code >= 500) and attempt < RETRIES:
                wait = retry_wait(e, attempt)
                print(f"  {e.code}, trying again in {wait:.0f}s", file=sys.stderr)
                time.sleep(wait)
                continue
            sys.exit(error_message(e))
        except urllib.error.URLError as e:
            sys.exit(f"Could not reach ElevenLabs: {e.reason}")


def list_voices(key, search=""):
    """The voices of the account (own, default and added library voices) that match the search, without doubles."""
    voices, token = {}, None
    for _ in range(20):
        query = {"page_size": 100, "include_total_count": "false"}
        if search:
            query["search"] = search
        if token:
            query["next_page_token"] = token
        reply = json.loads(request(key, "GET", "v2/voices?" + urllib.parse.urlencode(query)))
        for voice in reply.get("voices") or []:
            voices.setdefault(voice["voice_id"], voice)
        token = reply.get("next_page_token")
        if not reply.get("has_more") or not token:
            break
    return list(voices.values())


def describe(voice):
    labels = voice.get("labels") or {}
    traits = ", ".join(labels[k] for k in ("gender", "age", "accent", "language") if labels.get(k))
    languages = sorted({v["language"] for v in voice.get("verified_languages") or [] if v.get("language")})
    extra = (f"  [{traits}]" if traits else "") + (f"  verified: {', '.join(languages)}" if languages else "")
    return f"{voice['voice_id']}  {(voice.get('name') or '')[:32]:<32} {voice.get('category') or '':<12}{extra}"


def resolve_voice(key, voice):
    """The id of a voice given as an id or as a name (the whole name, or its beginning)."""
    if re.fullmatch(r"[A-Za-z0-9]{20}", voice):
        return voice
    found = list_voices(key, voice)
    wanted = voice.lower()
    matches = ([v for v in found if (v.get("name") or "").lower() == wanted]
               or [v for v in found if (v.get("name") or "").lower().startswith(wanted)])
    if len(matches) == 1:
        return matches[0]["voice_id"]
    if not matches:
        sys.exit(f"No voice named {voice!r} in your account; see --list-voices. A voice from the library has to be"
                 " added to your account first.")
    sys.exit(f"Several voices match {voice!r}; use an id:\n" + "\n".join("  " + describe(v) for v in matches))


def build_request(voice_id, text, a, seed=None):
    """(path, body) of one text-to-speech request, with only the settings that are set."""
    body = {"text": text, "model_id": a.model}
    if a.language_code:
        body["language_code"] = a.language_code
    voice_settings = {name: value for name, value in (
        ("stability", a.stability), ("similarity_boost", a.similarity), ("style", a.style), ("speed", a.speed),
        ("use_speaker_boost", a.speaker_boost)) if value is not None}
    if voice_settings:
        body["voice_settings"] = voice_settings
    if seed is not None:
        body["seed"] = seed
    if a.normalization:
        body["apply_text_normalization"] = a.normalization
    return f"v1/text-to-speech/{voice_id}?output_format={a.output_format}", body


def settings_of(path, body):
    """What the manifest keeps next to the text: everything of the request but the text."""
    return {**{k: v for k, v in body.items() if k != "text"}, "request": path.replace("?output_format=", " ")}


def optional(text):
    return None if text.strip().lower() in ("", "none") else text


def in_range(low, high):
    def parse(text):
        value = float(text)
        if not low <= value <= high:
            raise argparse.ArgumentTypeError(f"must be between {low} and {high}")
        return value
    return parse


def say(key, a, voice_id):
    """Makes <out>/<text>_<model>_<language>_<voice>_<settings>_take<n>.mp3 for each take, to compare by ear."""
    text = with_slashes(a.say, a.slashes)
    digest = hashlib.sha1(text.encode()).hexdigest()[:8]
    for take in range(1, a.takes + 1):
        seed = None if a.seed is None else a.seed + take - 1
        path, body = build_request(voice_id, text, a, seed)
        parts = [digest, a.model, a.language_code or "any", voice_id[:8]]
        for label, value in (("st", a.stability), ("sim", a.similarity), ("seed", seed)):
            if value is not None:  # a setting that is not set is the voice's own, and not in the name
                parts.append(f"{label}{value:g}")
        name = "_".join(parts + [f"take{take}"]) + ".mp3"
        if a.dry_run:
            print(f"POST {API}{path}\n{json.dumps(body, ensure_ascii=False, indent=1)}\n-> {a.out / name}")
            continue
        audio = request(key, "POST", path, body)
        a.out.mkdir(parents=True, exist_ok=True)
        (a.out / name).write_bytes(audio)
        with (a.out / "log.jsonl").open("a", encoding="utf-8") as log:
            log.write(json.dumps({"file": name, "ipa": a.say, **settings_of(path, body), "text": text},
                                 ensure_ascii=False) + "\n")
        print(f"made {a.out / name}")
    print(f"\nText sent: {text}\n{len(text) * a.takes} characters{' would be' if a.dry_run else ''} sent.")


def make_files(key, a, voice_id):
    manifests = {}
    made = kept = chars = 0
    missing = []
    for lang, path, ipa, label in clips(a.folder, set(a.unit)):
        if not ipa:
            missing.append(label)
            continue
        if a.limit and made >= a.limit:
            break
        text = with_slashes(str(ipa), a.slashes)
        request_path, body = build_request(voice_id, text, a, a.seed)
        settings = settings_of(request_path, body)
        audio_dir = lang / "audio"
        if lang not in manifests:
            file = audio_dir / MANIFEST
            manifests[lang] = json.loads(file.read_text("utf-8")) if file.exists() else {}
        manifest = manifests[lang]
        target = audio_dir / path
        done = manifest.get(path)
        if target.exists() and not a.overwrite and (done is None or done == {"text": text, "settings": settings}):
            kept += 1
            continue
        print(f"{'update' if target.exists() else 'create'} {lang.name}/audio/{path}  {text}")
        made += 1
        chars += len(text)
        if a.dry_run:
            continue
        audio = request(key, "POST", request_path, body)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(audio)
        manifest[path] = {"text": text, "settings": settings}
        (audio_dir / MANIFEST).write_text(json.dumps(manifest, ensure_ascii=False, indent=1, sort_keys=True), "utf-8")

    if missing:
        print(f"\nNo `ipa`, skipped ({len(missing)}):")
        for label in missing:
            print("  " + label)
    verb = "Would make" if a.dry_run else "Made"
    print(f"\n{verb} {made} files, {chars} characters (ElevenLabs bills per character; see your plan); kept {kept}.")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folder", nargs="?", type=Path, default=Path(__file__).resolve().parent.parent / "Resources",
                        help="the word folder with <language>/words/ (default: the repo's Resources)")
    parser.add_argument("--dry-run", action="store_true", help="only list what would be made, or show the request")
    parser.add_argument("--unit", action="append", default=[], help="only this unit id (repeatable)")
    parser.add_argument("--limit", type=int, metavar="N", help="make at most N files, to try settings on a few")
    parser.add_argument("--overwrite", action="store_true", help="make files again that exist, also those in no manifest")

    voice = parser.add_argument_group("voice and model (the defaults are the constants at the top of this file)")
    voice.add_argument("--model", default=MODEL_ID, metavar="MODEL_ID", help="default: %(default)s")
    voice.add_argument("--language-code", type=optional, default=LANGUAGE_CODE, metavar="CODE",
                       help="ISO 639-1, such as nl or de; none leaves it out (default: %(default)s)")
    voice.add_argument("--voice", default=VOICE, help="a voice id, or the name of a voice in your account")
    voice.add_argument("--stability", type=in_range(0, 1), default=STABILITY, metavar="0..1")
    voice.add_argument("--similarity", type=in_range(0, 1), default=SIMILARITY, metavar="0..1",
                       help="sent as similarity_boost")
    voice.add_argument("--style", type=in_range(0, 1), default=STYLE, metavar="0..1", help="not in eleven_v4")
    voice.add_argument("--speed", type=in_range(0.7, 1.2), default=SPEED, metavar="0.7..1.2", help="not in eleven_v4")
    voice.add_argument("--speaker-boost", action=argparse.BooleanOptionalAction, default=SPEAKER_BOOST)
    voice.add_argument("--seed", type=int, default=SEED, help="for repeatable output; with --takes, take n uses seed+n-1")
    voice.add_argument("--normalization", choices=["auto", "on", "off"], default=NORMALIZATION,
                       help="ElevenLabs' text normalization, try off if numbers or symbols get spelled out")
    voice.add_argument("--output-format", choices=MP3_FORMATS, default=OUTPUT_FORMAT, help="default: %(default)s")
    voice.add_argument("--slashes", choices=["word", "phrase", "none"], default=SLASHES,
                       help="IPA between slashes per word, around the whole phrase, or as written (default: %(default)s)")

    modes = parser.add_argument_group("other modes")
    modes.add_argument("--list-voices", nargs="?", const="", metavar="SEARCH",
                       help="list the voices of your account, optionally matching a search such as dutch, and stop")
    modes.add_argument("--say", metavar="IPA", help="make test mp3s of this IPA (no slashes needed) and stop")
    modes.add_argument("--takes", type=int, default=1, metavar="N", help="with --say, N takes of it (default: 1)")
    modes.add_argument("--out", type=Path, default=Path(__file__).resolve().parent / "voice-tests",
                       help="where --say writes (default: voice-tests next to this script)")
    a = parser.parse_args()

    key = os.environ.get(KEY_VARIABLE)
    if not key and (a.list_voices is not None or not a.dry_run):
        sys.exit(f"Set {KEY_VARIABLE} first; only --dry-run works without it.")
    if a.list_voices is not None:
        voices = list_voices(key, a.list_voices)
        for voice_ in sorted(voices, key=lambda v: (v.get("name") or "").lower()):
            print(describe(voice_))
        print(f"\n{len(voices)} voices.")
        return

    if a.model.startswith("eleven_v4") and (a.style is not None or a.speed is not None):
        print("Note: eleven_v4 has no style and speed controls, so ElevenLabs may ignore or refuse them.", file=sys.stderr)
    if a.takes < 1:
        sys.exit("--takes must be at least 1.")
    if not a.voice:
        if not a.dry_run:
            sys.exit("Give --voice (an id or a name), or set VOICE in this file; --list-voices shows them.")
        voice_id = "<voice>"
    elif key:
        voice_id = resolve_voice(key, a.voice)
    else:
        voice_id = a.voice  # --dry-run without a key: no lookup of a name

    if a.say is not None:
        say(key, a, voice_id)
    else:
        make_files(key, a, voice_id)


if __name__ == "__main__":
    main()
