"""Ash's breaching round clips (the other tool's extraction, ASH_파쇄탄_추출_20261125: 29 WAVs + manifest.json) into the mod.

Only these 29 files are converted: nothing else under assets/m6s/sounds is opened for writing, and tools/make_sound17.py
is NOT run (it would wipe s17/ and re-encode the 258 clips of the selected set). The conversion itself is that tool's
(imported: convert / write): one mono OGG Vorbis at the clip's own sample rate, channels averaged (the stereo explosion
and contact-C clips, and the 3-channel own-shot clip), leading and trailing silence below -60 dBFS cut with 5 ms kept.
No gain, fade, filter, pitch or cut inside a clip. Nothing is synthesised.

Where each file goes:
  wired   assets/m6s/sounds/s17/ash/<role>_<cache id>.ogg                          an s17_ash_* event of sounds.json plays it
  stored  assets/m6s/sounds/s17_store/candidate/ash/s_bonfirelauncher_shells/NN.ogg  the four shell clips: no event, never played
          (the user has not decided when a shell is heard)

The roles are the user's decisions of 2026-11-25 (E:/CurseForge/collab/진행상황.md, section 4) and the bank's structure
(the extraction's manifest.json: rows, handoff, bank_graphs). Nobody listened to these.

It adds the s17_ash_* events to sounds.json, their subtitles to the two lang files, and the 29 entries to
tools/sound17_manifest.json (every other entry and every other file's bytes are left exactly as they are; each json is
checked to round-trip byte for byte before it is rewritten). A clip whose ogg is already there with the hash the manifest
has is NOT encoded again, so running this twice changes nothing.

Usage:  py -3.13 tools/make_ash_sounds.py "<...>/ASH_파쇄탄_추출_20261125"
"""
import hashlib
import io
import json
import os
import sys

import soundfile as sf

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from make_sound17 import convert, write  # noqa: E402  (the mod's conversion; its main() is not run)

RES = os.path.join(HERE, "..", "src", "main", "resources", "assets", "m6s")
SOUNDS = os.path.join(RES, "sounds")
SET = "ASH_파쇄탄_추출_20261125"
GADGET = "애쉬 파쇄탄"
EXPLO, SHELLS = "Play_S_G_BonfireLauncher_Explo", "Play_S_G_BonfireLauncher_Shells"

# sounds.json event -> (attenuation_distance, rule, when it plays, ko subtitle, en subtitle)
EVENTS = {
    "s17_ash_fire": (32, "single (weapon bank event 698697417: the positional shot, two attenuations and aux sends on its mixers)",
                     "서버가 표시된 런처의 발사를 승인한 순간, 쏜 사람 위치에서 다른 플레이어에게 (AshRounds.onShoot)",
                     "파쇄탄 발사", "Breaching round fired"),
    "s17_ash_fire_own": (16, "single (weapon bank event 2630616041: the 3-channel shot with no attenuation: the shooter's own)",
                         "쏜 사람 본인에게만, 총기팩 발사음이 나던 자리에서 (mixin/AshGunSoundMixin -> client/AshSoundClient.ownShot)",
                         "파쇄탄 발사", "Breaching round fired"),
    "s17_ash_reload": (12, "single (weapon bank event 1922142754), bound to the reloading player (stops when the reload is cancelled)",
                       "표시된 런처의 장전 시작에 한 번, 장전하는 사람을 따라감 (AshRounds.onReload, Cues.ASH_RELOAD)",
                       "파쇄탄 런처 장전", "Breaching launcher reloading"),
    "s17_ash_contact": (16, "random of 12 (event 1860451557; the user's decision 2026-11-25: its four material groups A-D pooled, no switch)",
                        "탄이 첫 블록에 맞아 박히는 순간 한 번, 맞은 면에서 쏜 쪽으로 0.2칸 (AshRounds.impact)",
                        "파쇄탄이 박힘", "Breaching round sticks"),
    "s17_ash_explo_l1": (24, "random of 3 (container 655716653), layer 1 of 3 of " + EXPLO,
                         "실제 파쇄 순간, 세 층 함께 (ChargeEntity.ashBreach)", "파쇄탄 폭발", "Breaching round blast"),
    "s17_ash_explo_l2": (24, "random of 3 (container 799790192), layer 2 of 3 of " + EXPLO,
                         "실제 파쇄 순간, 세 층 함께 (ChargeEntity.ashBreach)", "파쇄탄 폭발", "Breaching round blast"),
    "s17_ash_explo_tail": (24, "random of 4 (container 907183543: the shared explosion tail), layer 3 of 3 of " + EXPLO,
                           "실제 파쇄 순간, 세 층 함께 (ChargeEntity.ashBreach)", "파쇄탄 폭발 잔향", "Breaching round blast tail"),
}
# what decides a row's event and file name: the explosion's and the contact's parent container, the weapon bank's cache id
BY_PARENT = {655716653: ("s17_ash_explo_l1", "explo_l1"), 799790192: ("s17_ash_explo_l2", "explo_l2"), 907183543: ("s17_ash_explo_tail", "explo_tail"),
             251738524: ("s17_ash_contact", "contact_a"), 616847419: ("s17_ash_contact", "contact_b"),
             919393642: ("s17_ash_contact", "contact_c"), 967566411: ("s17_ash_contact", "contact_d")}
BY_CACHE = {2583060348: ("s17_ash_fire", "fire_world"), 2824345860: ("s17_ash_fire_own", "fire_own"), 3010007093: ("s17_ash_reload", "reload")}
SHELL_PARENT = 285310207
WANT = {"s17_ash_fire": 1, "s17_ash_fire_own": 1, "s17_ash_reload": 1, "s17_ash_contact": 12, "s17_ash_explo_l1": 3, "s17_ash_explo_l2": 3,
        "s17_ash_explo_tail": 4}


def sha(b):
    return hashlib.sha256(b).hexdigest()


def load(path, crlf, tail):
    """a json of the mod with the way it is kept on disk; refuses a file that would not be written back byte for byte"""
    raw = open(path, "rb").read()
    d = json.loads(raw.decode("utf-8"))
    if text(d, crlf, tail) != raw:
        sys.exit(f"{path}: not kept the way this tool writes it; nothing changed")
    return d


def text(d, crlf, tail):
    s = json.dumps(d, ensure_ascii=False, indent=1) + tail
    return (s.replace("\n", "\r\n") if crlf else s).encode("utf-8")


def main():
    folder = sys.argv[1]
    src = json.load(open(os.path.join(folder, "manifest.json"), encoding="utf-8"))
    if len(src["rows"]) != 29:
        sys.exit(f"the extraction has {len(src['rows'])} rows, not 29")
    mpath = os.path.join(HERE, "sound17_manifest.json")
    man = load(mpath, True, "")
    sj = os.path.join(RES, "sounds.json")
    snd = load(sj, True, "")
    langs = {l: load(os.path.join(RES, "lang", l + ".json"), False, "\n") for l in ("en_us", "ko_kr")}
    old = {e["ogg"]: e for e in man["entries"]}
    names, entries, shell = {ev: [] for ev in EVENTS}, [], 0
    for r in src["rows"]:
        raw = open(os.path.join(folder, r["wav_relative"].replace("/", os.sep)), "rb").read()
        if sha(raw) != r["wav_sha256"]:
            sys.exit("hash mismatch: " + r["wav_relative"])
        if r["cache_id"] in BY_CACHE:
            ev, role = BY_CACHE[r["cache_id"]]
        elif r["parent_container"] in BY_PARENT:
            ev, role = BY_PARENT[r["parent_container"]]
        elif r["parent_container"] == SHELL_PARENT:
            ev, role = None, None
        else:
            sys.exit(f"cache {r['cache_id']}: no role for it")
        if ev:
            status, rel = "wired", f"s17/ash/{role}_{r['cache_id']}"
            names[ev].append("m6s:" + rel)
        else:
            shell += 1
            status, rel = "candidate", f"s17_store/candidate/ash/s_bonfirelauncher_shells/{shell:02d}"
        ogg = "assets/m6s/sounds/" + rel + ".ogg"
        out = os.path.join(SOUNDS, rel.replace("/", os.sep) + ".ogg")
        m, sr, ch, lead, trail = convert(raw, False)
        was = old.get(ogg)
        if not (was and os.path.exists(out) and sha(open(out, "rb").read()) == was["ogg_sha256"]):   # never encoded twice
            write(out, m, sr)
        pcm, _ = sf.read(io.BytesIO(raw), dtype="int16", always_2d=True)
        event = r["events"][0]
        entries.append({
            "ogg": ogg, "ogg_sha256": sha(open(out, "rb").read()), "status": status,
            "sound_events": ["m6s:" + ev] if ev else [], "rule": [EVENTS[ev][1]] if ev else [], "plays": [EVENTS[ev][2]] if ev else [],
            "gadget": GADGET, "scope": "implemented",
            "source_event": event["event_name"] or f"event {event['event_id']} (name not confirmed)", "source_file": r["wav_relative"],
            "source_wav_sha256": r["wav_sha256"], "source_pcm_sha256": sha(pcm.tobytes()),
            "user_label": {"s17_ash_reload": "장전음", "s17_ash_fire": "발사음", "s17_ash_fire_own": "발사음",
                           "s17_ash_contact": "접촉음 (12개 중 무작위)"}.get(ev) if ev else "탄피 (시점 미정: 보관만)",
            "hirc_path": [r["parent_class"].replace("CAk", "") + ":" + str(r["parent_container"]), "Sound:" + str(r["object_id"])],
            "rate": sr, "channels_in": ch, "channels_out": 1, "seconds": round(len(m) / sr, 4), "loop_kept_whole": False,
            "trimmed_lead_samples": int(lead), "trimmed_trail_samples": int(trail),
            "set": SET, "cache_id": r["cache_id"], "source_id": r["source_id"], "bank_id": r["bank_id"], "event_id": event["event_id"],
        })
    for ev, n in WANT.items():
        if len(names[ev]) != n:
            sys.exit(f"{ev}: {len(names[ev])} files, wanted {n}")
    if shell != 4:
        sys.exit(f"{shell} shell clips, wanted 4")
    # the manifest: the selected set's 258 entries as they are, then these 29
    man["entries"] = [e for e in man["entries"] if e.get("set") != SET] + entries
    man["files"] = len(man["entries"])
    man["counts"] = {k: sum(1 for x in man["entries"] if x["status"] == k) for k in ("wired", "candidate", "future")}
    man["ash"] = {"set": SET, "files": len(entries), "wired": sum(1 for e in entries if e["status"] == "wired"),
                  "stored": sum(1 for e in entries if e["status"] != "wired"), "tool": "tools/make_ash_sounds.py",
                  "user_decisions": "2026-11-25: cache 3010007093 reload; 2583060348 and 2824345860 fire; contact (event 1860451557) one random "
                                    "clip of all 12, no material switch; explosion one of L1 + one of L2 + one of the shared tail together; "
                                    "shells stored, not played (timing not decided)"}
    open(mpath, "wb").write(text(man, True, ""))
    # sounds.json: the s17_ash_* events after everything else (which is left exactly as it is)
    snd = {k: v for k, v in snd.items() if not k.startswith("s17_ash_")}
    for ev, (reach, *_rest) in EVENTS.items():
        snd[ev] = {"subtitle": f"subtitles.m6s.{ev}", "sounds": [{"name": n, "attenuation_distance": reach} for n in sorted(names[ev])]}
    open(sj, "wb").write(text(snd, True, ""))
    for lang, col in (("en_us", 4), ("ko_kr", 3)):
        d = {k: v for k, v in langs[lang].items() if not k.startswith("subtitles.m6s.s17_ash_")}
        for ev, row in EVENTS.items():
            d[f"subtitles.m6s.{ev}"] = row[col]
        open(os.path.join(RES, "lang", lang + ".json"), "wb").write(text(d, False, "\n"))
    print(f"{len(entries)} Ash files: {man['ash']['wired']} wired, {man['ash']['stored']} stored; {len(EVENTS)} events; manifest {man['files']} files")


if __name__ == "__main__":
    main()
