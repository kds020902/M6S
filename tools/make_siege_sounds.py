"""Cut the game's siege sounds out of the 19 clips the user reviewed (Siege_사운드_조사/sounds), and nothing else:
no synthesis, no other library. Every output is a mono OGG Vorbis in assets/m6s/sounds/siege/.

The cut points below were set from waveform analysis (10 ms RMS envelopes, onsets after a high-pass, band energy,
periodicity by cross-correlation) together with the work order's description of each clip. Nobody listened to them:
this tool runs where there is no audio out. What each cut is taken to be is written beside it.

Edits made to the material, all of them here: channel downmix (mean), cut, short fades at the cut ends, one gain per
group of cuts (so the cuts of one clip keep the balance they had in it), a 120 Hz high-pass on the thermite install
clip only (its 25-50 Hz rumble bed is as loud as the clicks), and for the two loops a 50 ms cross-fade into the
period before so the wrap is continuous.

On 2026-11-15 the user handed over five clips of his own, each named for what it is (USER below, the previews folder
of Siege_설치본_추출). They are cleaner than the mixed clips, so where one covers a moment it replaces the cut made
before: the hard breach's contact and install, the drone's landing; the gadget taken out and the C4's standing-by loop
are new. Sources written "user:<name>" are those WAVs. They are cut and faded like the rest, never stretched or
pitched; the C4 loop is the whole clip with its first 120 ms cross-faded into its end so the wrap is continuous.

2026-11-16, DO NOT RE-RUN THIS AS IT STANDS. Two things have moved on since the table below was last made:
  * the hard breach's install is back on the 2026-11-14 files (hard_install_contact.ogg and hard_install_corner1..4.ogg,
    the user's choice); CUTS below still describes the 2026-11-15 contact and makes no corner 2-4, so a run would
    overwrite the contact and corner 1. tools/m6s_audit.py pins the five files' hashes and fails if they change.
  * the user's selected 17-gadget set (tools/make_sound17.py, events s17_*) now plays at these moments instead of the
    cuts made here: breach_install, breach_press (Cues.BREACH), cluster_stick (Cues.CLUSTER), cluster_arm,
    cluster_launch, cluster_bomblet, drone_throw. Their files and events are kept (nothing was deleted), unplayed.
    hard_install_set was already unplayed. breach_trigger, breach_blast, drone_land, gadget_draw, c4_idle, c4_blast,
    the reinforcement, the barricade and the loops play as before.

Usage:  py -3.13 tools/make_siege_sounds.py <Siege_사운드_조사 folder> --user <previews folder> [--table out.md]
        (numpy and soundfile from the user site-packages; the folder's manifest.json hashes and the five user clips'
        hashes are checked first)
"""
import hashlib
import json
import os
import sys

import numpy as np
import soundfile as sf

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "src", "main", "resources", "assets", "m6s", "sounds", "siege")

# output, source, start s, end s, fade in ms, fade out ms, gain group, event, when it plays, volume/pitch, how it is cancelled
CUTS = [
    # --- reinforcement, 40 ticks (DeployClient since 2026-11-15: PLACED tick 6, unfolding ticks 9-24 (the piece plays 9-25.8), LOCK tick 30)
    ("reinforce_contact", "reinforce_deploy", 0.94, 1.30, 3, 40, "reinforce", "m6s:reinforce_contact",
     "보강 설치 tick 4 (바닥 접촉)", "1.0 / 1.0", "묶음 취소: 해당 플레이어+시도만 정지"),
    ("reinforce_rise", "reinforce_deploy", 1.48, 2.32, 5, 60, "reinforce", "m6s:reinforce_rise",
     "보강 설치 tick 8 (상승, tick 24.8에 끝남)", "1.0 / 1.0", "묶음 취소"),
    ("reinforce_lock", "reinforce_deploy", 4.37, 5.00, 5, 60, "reinforce", "m6s:reinforce_lock",
     "보강 설치 tick 26 (최대 타격 4.57 s가 tick 30 잠금에 옴)", "1.0 / 1.0", "묶음 취소; 성공 시 끝까지 재생"),
    # --- barricade, 60 ticks (SLAP 10, DOWN 30, SHOT1 34, SHOT2 44, KNOCK 52)
    ("barricade_slap", "barricade_deploy", 0.47, 0.76, 3, 40, "barricade", "m6s:barricade_slap",
     "바리케이드 설치 tick 10 (상단 접촉)", "1.0 / 1.0", "묶음 취소"),
    ("barricade_unfold", "barricade_deploy", 1.04, 1.53, 5, 20, "barricade", "m6s:barricade_unfold",
     "바리케이드 설치 tick 20 (펼침, tick 30에 끝남)", "1.0 / 1.0", "묶음 취소"),
    ("barricade_shot1", "barricade_deploy", 1.535, 1.90, 2, 40, "barricade", "m6s:barricade_shot1",
     "바리케이드 설치 tick 34 (고정 타격 1)", "1.0 / 1.0", "묶음 취소"),
    ("barricade_shot2", "barricade_deploy", 1.985, 2.36, 2, 40, "barricade", "m6s:barricade_shot2",
     "바리케이드 설치 tick 44 (고정 타격 2)", "1.0 / 1.0", "묶음 취소"),
    ("barricade_knock", "barricade_deploy", 2.64, 3.02, 3, 40, "barricade", "m6s:barricade_knock",
     "바리케이드 설치 tick 52 (확인 타격)", "1.0 / 1.0", "묶음 취소; 성공 시 끝까지 재생"),
    # --- hard breach install, 40 ticks (HARD_CONTACT 8, HARD_CORNERS 15/20/25/30, HARD_DONE 34): the user's two clips.
    # "서마 붙이는 소리" (2.03 s): a thud from 0.045 s that has died by 0.30 (-12 -> -44 dB), then other handling from
    # 0.48 on. The thud alone is the contact; it is over by tick 15.
    ("hard_install_contact", "user:서마 붙이는 소리", 0.030, 0.380, 2, 60, "hard_stick", "m6s:hard_install_contact",
     "하드 브리처 설치 tick 8 (벽에 붙이는 순간, tick 15에 끝남)", "1.0 / 1.0", "묶음 취소: 해당 플레이어+시도만 정지"),
    # "서마이트 설치" (2.14 s): a click at 0.04, near silence to 0.40, two heavy presses (onsets 0.42 and 0.86, peaks
    # 0.48 and 0.92) each dying away, quiet (-44 dB) at 1.40, then a rattle and three beeps to the end. One cue from
    # tick 15: the presses peak at ticks 16.6 and 25.4 (corners 1 and 3 are at 15 and 25) and it is quiet again by
    # tick 35 (HARD_DONE 34). The rattle and beeps after 1.41 s would run past the 40 tick hold: left out.
    ("hard_install_set", "user:서마이트 설치", 0.400, 1.410, 3, 60, "hard_set", "m6s:hard_install_set",
     "하드 브리처 설치 tick 15 (접촉음이 끝난 뒤 한 번; 누름 2회가 tick 16.6·25.4, tick 35.2에 끝남)", "1.0 / 1.0",
     "묶음 취소: 재생 중이면 즉시 정지, 아직이면 재생 안 함"),
    # the old install clip's first corner click lives on only as the cluster charge's drill ratchet
    ("hard_install_corner1", "thermite_install", 2.27, 2.42, 3, 25, "hard_install", "m6s:hard_install_corner1",
     "서버: 집속탄 드릴이 도는 동안 6 tick마다 (ChargeEntity.drilling). 하드 브리처 설치에는 더 이상 쓰지 않음", "0.7 / 0.7", "없음 (단발)"),
    # --- breach charge: install 20 ticks (BREACH_CONTACT 6, BREACH_SMOOTHED 18), the detonator, the blast
    ("breach_install", "breach_charge_no_ring", 1.79, 2.42, 3, 40, "breach_install", "m6s:breach_install",
     "일반 폭약 설치 tick 6 (접촉·펼침, tick 18.6에 끝남)", "1.0 / 1.0", "묶음 취소"),
    ("breach_press", "breach_charge_no_ring", 2.52, 2.74, 3, 40, "breach_install", "m6s:breach_press",
     "일반 폭약 설치 tick 18 (마무리 누름)", "1.0 / 1.0", "묶음 취소; 성공 시 끝까지 재생"),
    ("breach_trigger", "breach_charge_no_ring", 3.04, 3.34, 3, 30, "breach_install", "m6s:breach_trigger",
     "서버: 기폭기 누름 (ChargeEntity.trigger, BREACH만)", "0.8 / 1.0", "없음 (0.30 s 단발)"),
    ("breach_blast", "breach_charge_no_ring", 3.88, 5.00, 4, 350, "breach_blast", "m6s:breach_blast",
     "서버: 일반 폭약 폭발 (ChargeEntity.effects, TRIGGER 6 tick 뒤)", "2.0 / 1.0", "없음 (단발)"),
    # --- cluster charge: stuck on during the hold, arming at place, launch at the fuse's end, one blast per bomblet
    ("cluster_stick", "fuze_cluster_charge", 2.27, 2.58, 3, 40, "cluster_set", "m6s:cluster_stick",
     "집속탄 설치 tick 10 (벽에 붙임)", "1.0 / 1.0", "묶음 취소"),
    ("cluster_arm", "fuze_cluster_charge", 2.77, 4.10, 3, 40, "cluster_set", "m6s:cluster_arm",
     "서버: 집속탄 설치 완료 (ChargeEntity.place, 40 tick 카운트다운 시작)", "1.0 / 1.0", "없음 (1.33 s 단발)"),
    ("cluster_launch", "fuze_cluster_charge", 5.42, 5.95, 4, 60, "cluster_fire", "m6s:cluster_launch",
     "서버: 집속탄 작동 (ChargeEntity.detonate CLUSTER)", "1.5 / 1.0", "없음 (단발)"),
    ("cluster_bomblet", "fuze_cluster_charge", 9.62, 10.70, 6, 250, "cluster_fire", "m6s:cluster_bomblet",
     "서버: bomblet 1개 폭발마다 1회 (ChargeEntity.bomblet, 5회·8 tick 간격)", "1.8 / 1.0", "없음 (단발)"),
    # --- C4 (Superb Warfare's, the hostage mode's only): the blast alone
    ("c4_blast", "c4_action_no_ring", 2.24, 4.75, 4, 400, "c4_blast", "m6s:c4_blast",
     "서버: 인질 모드 C4 폭발 (C4Entity.explode → ParticleTool.playExplosionSounds 대체)", "4.0 / 1.0", "없음 (단발)"),
    # --- drone
    ("drone_throw", "drone_throw", 0.88, 1.40, 5, 60, "drone", "m6s:drone_throw",
     "서버: 드론 투척 (Drones.deploy, 엔티티 생성 성공)", "0.8 / 1.0", "없음 (단발)"),
    # "드론 떨어지는 소리" (0.85 s, stereo): the impact at 0.02-0.06 s and its rattle dying to -60 dB; the whole clip
    ("drone_land", "user:드론 떨어지는 소리", 0.000, 0.854, 1, 40, "drone_land", "m6s:drone_land",
     "서버: 드론 실제 착지 (Drones.landed)", "0.7 / 1.0", "없음 (단발)"),
    # --- a gadget taken out: "가젯 꺼내는소리" (0.59 s), the whole clip
    ("gadget_draw", "user:가젯 꺼내는소리", 0.000, 0.591, 1, 30, "gadget_draw", "m6s:gadget_draw",
     "서버: 손에 든 칸을 M6S 가젯으로 바꾼 뒤 2 tick 유지 (GadgetDraw.onTick)", "0.6 / 1.0", "없음 (0.59 s 단발)"),
    # --- barricade breaking
    ("barricade_break", "barricade_break", 0.10, 2.10, 3, 200, "barricade_break", "m6s:barricade_break",
     "서버: 바리케이드 판자가 떨어질 때 1회 (Breakables.knockOut)", "0.9~1.2 / 0.95~1.05", "없음 (단발)"),
]

# output, source, where the period is measured from (s), the period's rough length (s), event, when, volume/pitch, cancel
LOOPS = [
    ("jammer_loop", "mute_jammer_extended", 30.0, 9.459, "m6s:jammer_hum",
     "클라이언트: 재머 10블록 안에 들어오면 그 재머 위치에서 루프 (JamClient)", "0.35 / 1.0",
     "재머 제거·14블록 밖·월드 언로드·접속 종료 시 그 인스턴스 정지"),
    ("drone_jammed_loop", "jammed_drone_extended", 30.0, 12.767, "m6s:drone_jammed",
     "클라이언트: 카메라가 재밍된 드론일 때만 (JamClient.jammedView), 위치 없음", "0.5 / 1.0",
     "화면 이탈·다른 드론 전환·사망/관전 종료·차원 이동·접속 종료 시 정지"),
]

PEAK = {  # the loudest cut of each group peaks here (linear)
    "reinforce": 0.80, "barricade": 0.80, "hard_install": 0.70, "breach_install": 0.70, "breach_blast": 0.89,
    "cluster_set": 0.80, "cluster_fire": 0.89, "c4_blast": 0.89, "drone": 0.75, "barricade_break": 0.80,
    "hard_stick": 0.70, "hard_set": 0.70, "drone_land": 0.75, "gadget_draw": 0.60,
}
# cuts that are no longer made but that their group's gain was measured over: the cuts still made from the same clip
# (the drill's ratchet, the drone's throw) keep the level they had. source, start, end, fade in ms, fade out ms
GAIN_REF = {
    "hard_install": [("thermite_install", 1.82, 2.12, 3, 40), ("thermite_install", 2.44, 2.56, 3, 25),
                     ("thermite_install", 2.90, 2.99, 3, 25), ("thermite_install", 3.52, 3.68, 3, 25)],
    "drone": [("drone_throw", 1.65, 2.27, 2, 60)],
}
# the user's own clips (2026-11-15), name -> sha256 of the .wav
USER = {
    "서마 붙이는 소리": "fd99ead969984b4b2ad624f7392a05d50d9643754b42a904bb5f01e99dfc73bc",
    "서마이트 설치": "170c194ae28141d989011889bf58888355a41372fbe3e0c9277659a402af01fc",
    "가젯 꺼내는소리": "8d86631b5439812ce721856049849dc435bb307b91c553cbac6ea9eca6269c86",
    "드론 떨어지는 소리": "59e0373d6044fc2cf2a7448c951c4cd03c6d32f56b0593de5303fad708d93847",
    "시포 대기소리": "a84e33a26a50ea540a1cb124dfeb9942e66e9bbf8fd4107aa79fe342d5ff4cfa",
}
USER_DIR = None
# whole clips made into loops: output, source, cross-fade s, peak, event, when, volume/pitch, cancel
# "시포 대기소리" (12.57 s): a steady bed about -42 dB (1 to 3 kHz) with two runs of ticks (3.4-5.7 s, 10.1-12.2 s) that
# do not repeat exactly, so no shorter period is cut out of it: the whole clip loops.
WRAPS = [
    ("c4_idle_loop", "user:시포 대기소리", 0.120, 0.85, "m6s:c4_idle",
     "클라이언트: 인질 모드 C4가 9블록 안에 있으면 그 C4 위치에서 루프 (C4IdleClient)", "0.4 / 1.0",
     "C4 폭발·제거·언로드, 12블록 밖, 월드 언로드·접속 종료 시 그 인스턴스 정지"),
]
LOOP_PEAK = 0.50
HIGH_PASS = {"thermite_install": 120.0}
CROSS = 0.050


def check(folder):
    """every file as the manifest has it, or nothing is made"""
    items = json.load(open(os.path.join(folder, "manifest.json"), encoding="utf-8"))
    for it in items:
        h = hashlib.sha256(open(os.path.join(folder, it["file"]), "rb").read()).hexdigest()
        if h != it["sha256"]:
            sys.exit(f"hash mismatch: {it['file']}")
    return len(items)


def high_pass(m, sr, fc):
    """zero phase, a 4th order Butterworth's magnitude"""
    spec = np.fft.rfft(m)
    f = np.fft.rfftfreq(len(m), 1 / sr)
    return np.fft.irfft(spec / np.sqrt(1 + (fc / np.maximum(f, 1e-6)) ** 8), len(m))


def path_of(folder, name):
    if name.startswith("user:"):
        if USER_DIR is None:
            sys.exit("the user's clips are needed: --user <previews folder>")
        return os.path.join(USER_DIR, name[5:] + ".wav")
    return os.path.join(folder, "sounds", name + ".ogg")


def label(name):
    return name[5:] + ".wav" if name.startswith("user:") else name + ".ogg"


def mono(folder, name, frames=-1):
    x, sr = sf.read(path_of(folder, name), frames=frames, dtype="float64", always_2d=True)
    m = x.mean(axis=1)
    if name in HIGH_PASS:
        m = high_pass(m, sr, HIGH_PASS[name])
    return m, sr, x.shape[1]


def fade(x, sr, ms_in, ms_out):
    x = x.copy()
    a, b = max(1, int(sr * ms_in / 1000)), max(1, int(sr * ms_out / 1000))
    x[:a] *= np.sin(np.linspace(0, np.pi / 2, a)) ** 2
    x[-b:] *= np.cos(np.linspace(0, np.pi / 2, b)) ** 2
    return x


def write(name, x, sr):
    os.makedirs(OUT, exist_ok=True)
    path = os.path.join(OUT, name + ".ogg")
    with sf.SoundFile(path, "w", samplerate=sr, channels=1, format="OGG", subtype="VORBIS") as f:
        for i in range(0, len(x), 1 << 16):      # in blocks: one big Vorbis write has crashed libsndfile before
            f.write(x[i:i + (1 << 16)].astype(np.float32))
    return path


def period(m, sr, at, rough):
    """the clip repeats (the uploader looped it): the lag near `rough` at which it best matches itself"""
    a = int(at * sr)
    t = m[a:a + 2 * sr]
    lo, hi = int((rough - 0.05) * sr), int((rough + 0.05) * sr)
    best, lag = -2.0, lo
    tn = np.linalg.norm(t)
    for k in range(lo, hi):
        s = m[a + k:a + k + 2 * sr]
        r = float(np.dot(t, s) / (tn * np.linalg.norm(s) + 1e-12))
        if r > best:
            best, lag = r, k
    return lag, best


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    global USER_DIR
    table = sys.argv[sys.argv.index("--table") + 1] if "--table" in sys.argv else None
    if table in args:
        args.remove(table)
    USER_DIR = sys.argv[sys.argv.index("--user") + 1] if "--user" in sys.argv else None
    if USER_DIR in args:
        args.remove(USER_DIR)
    folder = args[0]
    print(f"manifest: {check(folder)} files, hashes ok")
    for name, want in USER.items():
        if hashlib.sha256(open(path_of(folder, "user:" + name), "rb").read()).hexdigest() != want:
            sys.exit(f"hash mismatch: {name}.wav")
    print(f"user clips: {len(USER)} files, hashes ok")
    cache, cut = {}, {}
    for out, src, t0, t1, fi, fo, group, *_ in CUTS:
        if src not in cache:
            cache[src] = mono(folder, src)
        m, sr, ch = cache[src]
        cut[out] = (fade(m[int(round(t0 * sr)):int(round(t1 * sr))], sr, fi, fo), sr, ch)
    ref = {g: [] for g in PEAK}        # what each group's one gain is measured over: its cuts, and those it had
    for c in CUTS:
        ref[c[6]].append(cut[c[0]][0])
    for g, regions in GAIN_REF.items():
        for src, t0, t1, fi, fo in regions:
            if src not in cache:
                cache[src] = mono(folder, src)
            m, sr, _ = cache[src]
            ref[g].append(fade(m[int(round(t0 * sr)):int(round(t1 * sr))], sr, fi, fo))
    gain = {g: PEAK[g] / max(np.abs(x).max() for x in ref[g]) for g in PEAK}
    rows = []
    for out, src, t0, t1, fi, fo, group, event, when, vp, cancel in CUTS:
        x, sr, ch = cut[out]
        x = x * gain[group]
        write(out, x, sr)
        db = 20 * np.log10(gain[group])
        print(f"{out}.ogg  {src} {t0:.3f}-{t1:.3f}  {len(x) / sr:.3f} s  peak {np.abs(x).max():.2f}  gain {db:+.1f} dB")
        rows.append((f"siege/{out}.ogg", label(src), f"{t0:.3f}", f"{t1:.3f}", event, when,
                     f"{ch}→1 (mono, {sr} Hz)", f"{vp} (편집 게인 {db:+.1f} dB)", cancel))
    for out, src, at, rough, event, when, vp, cancel in LOOPS:
        m, sr, ch = mono(folder, src, frames=int(sf.info(os.path.join(folder, "sounds", src + ".ogg")).samplerate * 60))
        lag, r = period(m, sr, at, rough)
        a, n = int(at * sr), int(CROSS * sr)
        x = m[a:a + lag].copy()
        w = np.sin(np.linspace(0, np.pi / 2, n)) ** 2      # the end of the period fades into what led up to its start
        x[-n:] = x[-n:] * (1 - w) + m[a - n:a] * w
        g = LOOP_PEAK / np.abs(x).max()
        x *= g
        write(out, x, sr)
        seam = abs(x[-1] - x[0])
        db = 20 * np.log10(g)
        print(f"{out}.ogg  {src} {at:.3f}-{at + lag / sr:.3f}  period {lag} samples = {lag / sr:.4f} s (self-match r={r:.3f})  "
              f"wrap step {seam:.4f}  gain {db:+.1f} dB")
        rows.append((f"siege/{out}.ogg", f"{src}.ogg", f"{at:.3f}", f"{at + lag / sr:.3f}", event, when,
                     f"{ch}→1 (mono, {sr} Hz), 루프 {lag / sr:.3f} s", f"{vp} (편집 게인 {db:+.1f} dB)", cancel))
    for out, src, cross, peak, event, when, vp, cancel in WRAPS:
        m, sr, ch = mono(folder, src)
        n = int(cross * sr)
        x = m[n:].copy()
        w = np.linspace(0, np.pi / 2, n)       # equal power: the bed is noise, its two ends are not in phase
        x[-n:] = x[-n:] * np.cos(w) + m[:n] * np.sin(w)
        g = peak / np.abs(x).max()
        x *= g
        write(out, x, sr)
        db = 20 * np.log10(g)
        print(f"{out}.ogg  {label(src)} {cross:.3f}-{len(m) / sr:.3f}  loop {len(x) / sr:.3f} s  wrap step {abs(x[-1] - x[0]):.4f}  "
              f"gain {db:+.1f} dB")
        rows.append((f"siege/{out}.ogg", label(src), f"{cross:.3f}", f"{len(m) / sr:.3f}", event, when,
                     f"{ch}→1 (mono, {sr} Hz), 루프 {len(x) / sr:.3f} s", f"{vp} (편집 게인 {db:+.1f} dB)", cancel))
    if table:
        head = "| 출력 파일 | 입력 파일 | 시작 초 | 끝 초 | 이벤트 | 시작 tick / 서버 사건 | 채널 | 볼륨·피치 | 취소 방식 |"
        with open(table, "w", encoding="utf-8") as f:
            f.write("# 음원 구간표 (tools/make_siege_sounds.py가 만든 표)\n\n")
            f.write("- 출력 경로: `src/main/resources/assets/m6s/sounds/` 아래 (jar 안에서는 `assets/m6s/sounds/`).\n")
            f.write("- 구간은 **직접 들어 보고 정한 것이 아닙니다.** 10 ms RMS 포락선, 고역 통과 뒤의 온셋, 대역 에너지, "
                    "자기 상관(루프 주기) 분석과 지시서의 파일 설명으로 정했습니다.\n")
            f.write("- 편집: 채널 평균(mono), 구간 절단, 절단부 짧은 페이드, 묶음별 게인 1개. `thermite_install`만 120 Hz 고역 통과"
                    "(25~50 Hz 럼블 제거). 루프 2개는 한 주기를 잘라 끝 50 ms를 직전 구간과 교차 페이드. 합성음·외부 음원 없음.\n")
            f.write("- `.wav` 입력 5개는 2026-11-15에 사용자가 직접 이름을 붙여 준 클립(Siege_설치본_추출/previews)입니다. 같은 순간을 "
                    "다루던 이전 절단(하드 브리처 접촉·코너 4개, 드론 착지)을 대체합니다. 늘이기·피치 변경 없음. "
                    "C4 대기 루프는 클립 전체를 쓰고 처음 120 ms를 끝에 교차 페이드해 이음새를 없앴습니다.\n")
            f.write("- 설치 묶음(보강·바리케이드·일반 폭약·하드 브리처·집속탄 설치)의 tick은 설치 시작 메시지를 받은 뒤 "
                    "클라이언트 게임 시간 기준입니다.\n\n")
            f.write(head + "\n|" + "---|" * 9 + "\n")
            for r in rows:
                f.write("| " + " | ".join(r) + " |\n")
        print("table:", table)


if __name__ == "__main__":
    main()
