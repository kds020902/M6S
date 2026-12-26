"""The user's selected 17-gadget sound set (Claude_M6S_선택17종_통합본/01_사용할_17종_소리, 258 WAVs) into the mod.

Nothing is synthesised and nothing from outside the set is used. Each WAV becomes one mono OGG Vorbis at its own
sample rate (the mod's convention, tools/make_siege_sounds.py): channels averaged, leading and trailing silence
(below -60 dBFS, 5 ms kept) cut from the one-shots, loops left whole. No gain, fade, filter, pitch or cut inside a clip.

Where each file goes:
  wired      assets/m6s/sounds/s17/<gadget>/...        an event of sounds.json (WIRED below) plays it
  candidate  assets/m6s/sounds/s17_store/candidate/... a gadget the mod has, but no moment for it yet / to be auditioned
  future     assets/m6s/sounds/s17_store/future/...    a gadget the mod does not have: stored only
Nothing under s17_store/ is in sounds.json: no event can play it.

It rewrites the s17_* events of sounds.json, their subtitles in the two lang files, and tools/sound17_manifest.json
(every shipped ogg: its sha256, its source WAV and that WAV's sha256, the original event, the container it sat in).

Nobody listened to these: the grouping below is from the event names, the bank structure (재생구조_근거/선택이벤트_HIRC.jsonl:
random / switch / layer containers), durations and waveform measurements.

Usage:  py -3.13 tools/make_sound17.py "<...>/01_사용할_17종_소리"      (numpy and soundfile from the user site-packages)
"""
import hashlib
import io
import json
import os
import shutil
import sys

import numpy as np
import soundfile as sf

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "..", "src", "main", "resources", "assets", "m6s")
SOUNDS = os.path.join(RES, "sounds")
SILENCE = 10 ** (-60 / 20)
PAD = 0.005

P, S = "Play_F_G_", "Play_S_G_"
# event id -> (gadget folder, original event, file numbers (the NN_ of the set's file names; None: every file),
#              attenuation, loop, rule, when it plays, ko subtitle, en subtitle)
WIRED = {
    # ---- hard breach (thermite). Install-type clips are NOT wired (the user's 2026-11-14 install files stay).
    "s17_hard_trigger": ("thermite", P + "ThermiteCharge_Trigger", None, 16, False, "single",
                         "기폭기 누름 (ChargeEntity.detonateNext, HARD)", "하드 브리처 기폭기", "Hard breach detonator"),
    "s17_hard_burn": ("thermite", S + "ThermiteCharge_Activation", None, 24, False, "single, bound to the charge (stops when it goes off or is removed)",
                      "기폭 후 연소 59틱 (client/Set17Sounds, 폭발·제거 시 정지)", "서마이트 연소", "Thermite burning"),
    # Explo is a layer of three random groups; the set has files of two. Group 982323351 (02, 03) is the same audio
    # as the cluster charge's Explo 06 (cross-correlation 0.99 / 0.92): not wired for the thermite.
    "s17_hard_explo": ("thermite", S + "ThermiteCharge_Explo", [1, 4], 24, False, "random of 2 (group 907630859)",
                       "연소 끝 폭발 (ChargeEntity.detonate HARD)", "서마이트 폭발", "Thermite blast"),
    # ---- breach charge
    "s17_breach_equip": ("breach", P + "SheetCharge_Equip", None, 12, False, "random of 3",
                         "브리칭 차지를 손에 듦 (GadgetDraw)", "브리칭 차지를 꺼냄", "Breach charge taken out"),
    # Deployed_V2 is a switch by surface (93 values) into two random groups; the default switch's group here
    "s17_breach_deployed": ("breach", P + "SheetCharge_Deployed_V2", [1, 2, 3, 5], 16, False, "random of 4 (switch default group 836207356)",
                            "설치 tick 6 벽 접촉 (Cues.BREACH)", "브리칭 차지 설치", "Breach charge set"),
    # SheetCharge_Trigger is not wired: its main click is 0.36-0.43 s in, after the mod's 6 tick (0.3 s) bang. The
    # 0.30 s m6s:breach_trigger stays for the breach and the cluster charge.
    # Explo is a layer of three random groups; the set has one of them (delayed, quiet, bright: the tail). The bang
    # stays m6s:breach_blast and this plays with it.
    "s17_breach_explo_tail": ("breach", S + "SheetCharge_Explo", None, 24, False, "random of 2 (group 839148200), layered with m6s:breach_blast",
                              "폭발 (ChargeEntity.effects)", "브리칭 차지 폭발 잔향", "Breach charge blast tail"),
    # ---- cluster charge
    "s17_cluster_set": ("cluster", P + "ClusterCharge_Plant", None, 16, False, "single",
                        "설치 tick 2부터 한 번 (Cues.CLUSTER; 누름 2회가 tick 10·19 부근)", "집속탄 설치", "Cluster charge set"),
    # ClusterCharge_Trig is not wired: 0.5 s of handling before its click, which would come after the hole (6 ticks).
    "s17_cluster_activation": ("cluster", S + "ClusterCharge_Activation", None, 24, False, "random of 3",
                               "작동 시작: 벽 관통 순간 또는 드릴 시작 (ChargeEntity)", "집속탄 작동", "Cluster charge activates"),
    "s17_cluster_launch": ("cluster", S + "ClusterCharge_Detonation", None, 24, False, "random of 2",
                           "자탄 발사마다 (ChargeEntity.launch)", "집속탄 자탄 발사", "Cluster grenade launched"),
    "s17_cluster_fuse": ("cluster", S + "ClusterCharge_Fuse_Lp", None, 16, True, "random of 7, loop bound to the grenade",
                         "자탄이 날아가는 동안 (client/Set17Sounds, 폭발 시 정지)", "집속탄 자탄 신관", "Cluster grenade fuse"),
    "s17_cluster_explo": ("cluster", S + "ClusterCharge_Explo", [1, 3, 4, 5], 24, False, "random of 4 (group 156923998), layer 1 of 2",
                          "자탄 폭발 (ChargeEntity.boom)", "집속탄 자탄 폭발", "Cluster grenade blast"),
    "s17_cluster_explo_tail": ("cluster", S + "ClusterCharge_Explo", [2, 6], 24, False, "random of 2 (group 178159416), layer 2 of 2",
                               "자탄 폭발 (ChargeEntity.boom)", "집속탄 자탄 폭발 잔향", "Cluster grenade blast tail"),
    # ---- drone
    "s17_drone_equip": ("drone", P + "GDrone_Equip", None, 12, False, "single",
                        "드론을 손에 듦 (GadgetDraw)", "드론을 꺼냄", "Drone taken out"),
    "s17_drone_throw": ("drone", P + "GDrone_Throw", None, 12, False, "random of 2",
                        "투척 (Drones.deploy)", "드론 투척", "Drone thrown"),
    "s17_drone_impact_low_a": ("drone", S + "GDrone_Impact_Low", [1], 12, False, "single, layer 1 of 2",
                               "투척 중 약한 튕김 (DroneEntity.travel)", "드론 충돌", "Drone bumps"),
    "s17_drone_impact_low_b": ("drone", S + "GDrone_Impact_Low", [2, 3, 4, 5, 6], 12, False, "random of 5, layer 2 of 2",
                               "투척 중 약한 튕김 (DroneEntity.travel)", "드론 충돌", "Drone bumps"),
    "s17_drone_impact_high_a": ("drone", S + "GDrone_Impact_High", [5], 12, False, "single, layer 1 of 2",
                                "투척 중 강한 튕김 (DroneEntity.travel)", "드론 충돌", "Drone bumps"),
    "s17_drone_impact_high_b": ("drone", S + "GDrone_Impact_High", [1, 2, 3, 4, 6], 12, False, "random of 5, layer 2 of 2",
                                "투척 중 강한 튕김 (DroneEntity.travel)", "드론 충돌", "Drone bumps"),
    # GDrone_Jump is not wired: the event's own jump variations (random container 199667914) are not in the set; the
    # one file it has is a quiet servo with clacks 1.15 and 1.9 s in. m6s:drone_jump stays.
    "s17_drone_land_low_a": ("drone", S + "GDrone_Land_Low", [1, 2, 4], 12, False, "random of 3 (group 590374946), layer 1 of 2",
                             "조종 중 낮은 착지 (DroneEntity.causeFallDamage)", "드론 착지", "Drone lands"),
    "s17_drone_land_low_b": ("drone", S + "GDrone_Land_Low", [3, 5], 12, False, "random of 2 (group 905585946), layer 2 of 2",
                             "조종 중 낮은 착지 (DroneEntity.causeFallDamage)", "드론 착지", "Drone lands"),
    "s17_drone_land_high_a": ("drone", S + "GDrone_Land_High", [2, 3, 5], 12, False, "random of 3 (group 179622770), layer 1 of 2",
                              "조종 중 높은 착지 (DroneEntity.causeFallDamage)", "드론 착지", "Drone lands"),
    "s17_drone_land_high_b": ("drone", S + "GDrone_Land_High", [1, 4], 12, False, "random of 2 (group 328610622), layer 2 of 2",
                              "조종 중 높은 착지 (DroneEntity.causeFallDamage)", "드론 착지", "Drone lands"),
    # Engine is nested layers blended by a game parameter whose curves are not in the bank dump. Wired: the one
    # two-member blend (604845196), cross-faded by speed. The other eight members are candidates.
    "s17_drone_engine_slow": ("drone", S + "GDrone_Engine", [6], 12, True, "loop, layer (blend 604845196) by speed",
                              "드론 주행 저속 (client/DroneSound)", "드론 모터", "Drone motor"),
    "s17_drone_engine_fast": ("drone", S + "GDrone_Engine", [8], 12, True, "loop, layer (blend 604845196) by speed",
                              "드론 주행 고속 (client/DroneSound)", "드론 모터", "Drone motor"),
    "s17_drone_turn_a": ("drone", S + "GDrone_Rotate", [1], 12, True, "loop, layer 1 of 2",
                         "드론 회전 중 (client/DroneSound)", "드론 회전", "Drone turns"),
    "s17_drone_turn_b": ("drone", S + "GDrone_Rotate", [2], 12, True, "loop, layer 2 of 2",
                         "드론 회전 중 (client/DroneSound)", "드론 회전", "Drone turns"),
    "s17_drone_deactivate": ("drone", S + "GDrone_Deactivate", None, 12, False, "single",
                             "드론 파괴 (DroneEntity.die)", "드론 꺼짐", "Drone goes dead"),
    # ---- toxic gas
    "s17_gas_stick": ("gas", P + "ToxicSmoke_Stick", None, 16, False, "random of 4",
                      "통이 바닥에 닿아 멈춤 (GasCloud.onLeave)", "가스통이 붙음", "Gas canister sticks"),
    "s17_gas_explo": ("gas", S + "ToxicSmoke_Explo_V2", None, 20, False, "single",
                      "가스 분출 시작 (gas_grenade display의 death 소리)", "가스 분출", "Gas bursts out"),
    # Lp is a layer of two; the set has one (a very quiet bed, rms -46 dBFS). It plays with the loop that was there.
    "s17_gas_loop": ("gas", S + "ToxicSmoke_Lp", None, 16, True, "loop bound to the cloud, layer 1 of 2 (the other is not in the set)",
                     "가스 구름이 있는 동안, 기존 루프와 함께 (client/GasClient)", "가스가 퍼짐", "Gas hisses"),
    # ---- jammer: the set has its Disarm only
    "s17_jammer_disarm": ("jammer", S + "JammingDevice_Disarm", None, 12, False, "single",
                          "회수 완료, 재머가 꺼지는 순간 (Jammer.pick)", "재머 해제", "Jammer disarmed"),
    # ---- deployable shield
    "s17_shield_equip": ("shield", P + "DeployableShield_Equip", None, 12, False, "random of 3",
                         "방패 키트를 손에 듦 (GadgetDraw)", "이동식 방패를 꺼냄", "Deployable shield taken out"),
    # Plant is a switch by surface into four random groups. The sledge's user-named clips name two of them: every
    # surface on which the hammer plays "나무 바닥 부숨" is in group 681450159; metal, drywall and hard walls are in the
    # default group 280008120 (which has the user's "이동식 방패 설치"). The other two groups' surfaces are unknown.
    "s17_shield_set": ("shield", P + "DeployableShield_Plant", [8, 10], 16, False, "random of 2 (switch default group 280008120)",
                       "설치 tick 4 바닥에 세움, 나무 아닌 바닥 (Cues.SHIELD)", "이동식 방패를 세움", "Deployable shield set down"),
    "s17_shield_set_wood": ("shield", P + "DeployableShield_Plant", [1, 2, 7, 9], 16, False, "random of 4 (switch group 681450159: wooden floors)",
                            "설치 tick 4 바닥에 세움, 나무 바닥 (Cues.SHIELD_WOOD)", "이동식 방패를 세움", "Deployable shield set down"),
    "s17_shield_expand": ("shield", P + "DeployableShield_Expand", None, 16, False, "random of 5",
                          "설치 tick 8 날개가 펴짐 (Cues.SHIELD)", "이동식 방패가 펴짐", "Deployable shield opens"),
    "s17_shield_pickup": ("shield", P + "DeployableShield_PickUp", None, 16, False, "random of 3",
                          "회수 완료, 접히는 순간 (ShieldPickup.take)", "이동식 방패 회수", "Deployable shield picked up"),
    "s17_shield_destroyed": ("shield", P + "DeployableShield_Destruction", None, 20, False, "random of 3",
                             "방패 파괴 (Breakables.destroyShield)", "이동식 방패 파괴", "Deployable shield destroyed"),
    # ---- sledgehammer: the two Draw clips and the user's four named hits, each for its own condition
    "s17_sledge_draw": ("sledge", P + "Sledgehammer_Draw", None, 12, False, "random of 2",
                        "해머를 손에 듦 (GadgetDraw)", "해머를 꺼냄", "Hammer taken out"),
    "s17_sledge_wood_floor": ("sledge", P + "Sledgehammer_Hit", ["나무 바닥 부숨"], 24, False, "switch: wooden floor (or wooden hatch) broken",
                              "타격 tick 6, 나무 바닥·나무 해치를 부숨 (Sledge.block)", "해머가 나무 바닥을 부숨", "Hammer breaks a wooden floor"),
    "s17_sledge_drywall": ("sledge", P + "Sledgehammer_Hit", ["부술수 있는 석고벽"], 24, False, "switch: breakable wall broken",
                           "타격 tick 6, 부술 수 있는 벽을 부숨 (Sledge.block)", "해머가 벽을 부숨", "Hammer breaks a wall"),
    "s17_sledge_metal": ("sledge", P + "Sledgehammer_Hit", ["철 재질 때림"], 24, False, "switch: metal hit (steel reinforcement, the deployable shield)",
                         "타격 tick 6, 강화벽·이동식 방패를 때림 (Sledge.block)", "해머가 철판을 때림", "Hammer rings off metal"),
    "s17_sledge_hard_wall": ("sledge", P + "Sledgehammer_Hit", ["강철이 아닌 부술수 없는 벽 때림"], 24, False, "switch: unbreakable wall that is not steel",
                             "타격 tick 6, 콘크리트·벽돌·단단한 벽·장선을 때림 (Sledge.block)", "해머가 단단한 벽을 때림", "Hammer strikes a hard wall"),
    # ---- Rook's armour pack (2026-11-16, siege/ArmorPackEntity, siege/ArmorPlates). All five events are first-person
    # (F) ones. Equip, Plant, Interact and Exit are random containers; Entry is a single sound. Entry / Interact / Exit
    # are taken as the three stages of taking a plate, in the order of their names: nobody listened, and no clip or
    # bank data says where each begins (Entry runs to its last sample without a fade, Exit's loudest hit is 0.8-1.25 s in).
    "s17_pack_equip": ("armor_crate", P + "ArmorCrate_Equip", None, 12, False, "random of 2",
                       "방탄판 상자를 손에 듦 (GadgetDraw)", "방탄판 상자를 꺼냄", "Armour pack taken out"),
    "s17_pack_set": ("armor_crate", P + "ArmorCrate_Plant", None, 16, False, "random of 2",
                     "설치 tick 6부터 한 번 (Cues.PACK_SET; 첫 타격이 바닥 접촉 tick 11, 0.9초 지점이 덮개 열림 tick 24)", "방탄판 상자를 내려놓음", "Armour pack set down"),
    "s17_pack_entry": ("armor_crate", P + "ArmorCrate_Entry", None, 12, False, "single",
                       "방탄판 받기 tick 0, 손을 뻗음 (Cues.PACK_TAKE)", "방탄판에 손을 뻗음", "Reaching for an armour plate"),
    "s17_pack_interact": ("armor_crate", P + "ArmorCrate_Interact", None, 12, False, "random of 2",
                          "방탄판 받기 tick 22, 판을 잡아 꺼냄 (Cues.PACK_TAKE)", "방탄판을 꺼냄", "Armour plate taken out"),
    "s17_pack_exit": ("armor_crate", P + "ArmorCrate_Exit", None, 12, False, "random of 3",
                      "방탄판 받기 tick 44, 판을 몸에 넣음 (Cues.PACK_TAKE)", "방탄판을 착용함", "Armour plate put on"),
    # ---- Thunderbird's Kona station (2026-11-16, siege/KonaEntity, siege/Kona). Idle has no clip in the set: silent.
    # Activation is 5.000 s exactly, a quiet steady bed with its loudest hit 0.09 s before its end, and the bank has a
    # Stop event for it; Activated is a 0.85 s one-shot that starts on its hit. Read from that (not listened to):
    # Activation = the station coming back up, ending as it is ready; Activated = the moment it treats someone.
    "s17_kona_equip": ("kona", P + "KonaStation_Equip", None, 12, False, "single",
                       "코나 스테이션을 손에 듦 (GadgetDraw)", "코나 스테이션을 꺼냄", "Kona station taken out"),
    "s17_kona_deploy": ("kona", P + "KonaStation_Deploy", None, 16, False, "single",
                        "설치 tick 0부터 한 번 (Cues.KONA_SET; 0.75초 타격이 바닥 접촉 tick 15, 2.2초 타격이 완료 tick 44)", "코나 스테이션 설치", "Kona station set down"),
    "s17_kona_pickup": ("kona", P + "KonaStation_PickUp", None, 16, False, "single",
                        "회수 tick 0부터 한 번 (Cues.KONA_PICK; 0.93초 타격이 들어 올리는 tick 20 직전)", "코나 스테이션 회수", "Kona station picked up"),
    "s17_kona_activated": ("kona", S + "KonaStation_Activated", None, 16, False, "single",
                           "회복을 적용하는 순간 (KonaEntity.treat)", "코나 스테이션이 치료함", "Kona station treats"),
    "s17_kona_activation": ("kona", S + "KonaStation_Activation", None, 16, False, "single, bound to the station (stops when it is taken up or destroyed)",
                            "재사용 대기 마지막 100틱, 끝이 준비 완료 (client/KitClient)", "코나 스테이션 재가동", "Kona station coming back up"),
    "s17_kona_deactivate": ("kona", S + "KonaStation_Deactivate", None, 16, False, "single",
                            "치료 22틱 뒤 대기 상태로 꺼질 때 (KonaEntity.tick)", "코나 스테이션 대기", "Kona station powers down"),
    "s17_kona_destruction": ("kona", S + "KonaStation_Destruction", None, 20, False, "random of 2",
                             "코나 스테이션 파괴 (KonaEntity.destroyed)", "코나 스테이션 파괴", "Kona station destroyed"),
    # ---- Mira's Black Mirror (2026-11-16, siege/BlackMirror). Equip and Break are first-person (F) events, Plant and
    # Destruction world (S) ones. Plant plays TWO sounds at once (two actions of the event, one sound each, both 4.54 s):
    # 01 the hits (0.05-0.15 s the loudest, then 1.0-1.1, 1.8-2.0, 2.6-2.75 s; quiet by 3.3 s), 02 a quiet bed under them.
    # Destruction plays two random groups at once: 303763968 (01, 02, 05: mono, loud, 1.8-2.0 s) and 1012871189 (03, 04,
    # 06, 07, 08: stereo, quiet, about 1 s). Read from the bank's structure and measured; nobody listened.
    # 2026-11-16, the canister (siege/BlackMirror.requestEject / popDue; the user: wire them to the ejection by the bank's
    # event -> action -> sound grouping). S_G_OneWayMirror_Deployed_Piston: one action, one sound: the pressure going.
    # S_G_OneWayMirror_Deployed_Explosion: four Play actions of one event, played together at the glass's pop: two
    # single sounds (01: action 471407177; 04: action 970502457) and two random containers (331887938: 02 05 07 09;
    # 900717534: 03 06 08 10 11). Four layers, each its own event; never one random bag of eleven, never all in a row.
    # These twelve files were first stored (future) and were moved in byte for byte, not converted again (their
    # manifest hashes are the stored ones). Nobody listened: the order Piston then Explosion is from the names and the
    # clips' envelopes (Piston loud for its first 0.34 s). 2026-11-17: the pop is BlackMirror.POP = 6 ticks after it, chosen
    # from the measured envelopes (Piston 20 dB down by 0.28 s; every Explosion layer starts at once): see BlackMirror.POP.
    # F_G_OneWayMirror_Plant and S_G_OneWayMirror_Equip have no clip in the set: those two moments are silent.
    "s17_mirror_equip": ("mirror", P + "OneWayMirror_Equip", None, 12, False, "single",
                         "일방향 거울을 손에 듦 (GadgetDraw)", "일방향 거울을 꺼냄", "Black Mirror taken out"),
    "s17_mirror_set_a": ("mirror", S + "OneWayMirror_Plant", [1], 16, False, "single, layer 1 of 2 (the event's two sounds)",
                         "설치 tick 5부터 한 번 (Cues.MIRROR_SET; 첫 타격이 벽 접촉 tick 7, 이후 타격 tick 26·43·58)", "일방향 거울 설치", "Black Mirror set into the wall"),
    "s17_mirror_set_b": ("mirror", S + "OneWayMirror_Plant", [2], 16, False, "single, layer 2 of 2 (the event's two sounds)",
                         "설치 tick 5부터 한 번, A와 함께 (Cues.MIRROR_SET)", "일방향 거울 설치", "Black Mirror set into the wall"),
    "s17_mirror_break": ("mirror", P + "OneWayMirror_Break", None, 20, False, "random of 4",
                         "유리가 금 가는 순간 한 번 (BlackMirror.shatter)", "일방향 거울에 금이 감", "Black Mirror cracks"),
    "s17_mirror_destruction_a": ("mirror", S + "OneWayMirror_Destruction", [1, 2, 5], 24, False, "random of 3 (group 303763968), layer 1 of 2",
                                 "거울이 달린 벽이 폭약으로 뚫려 장비가 파괴됨 (BlackMirror.destroy)", "일방향 거울 파괴", "Black Mirror destroyed"),
    "s17_mirror_destruction_b": ("mirror", S + "OneWayMirror_Destruction", [3, 4, 6, 7, 8], 24, False, "random of 5 (group 1012871189), layer 2 of 2",
                                 "거울이 달린 벽이 폭약으로 뚫려 장비가 파괴됨 (BlackMirror.destroy)", "일방향 거울 파괴", "Black Mirror destroyed"),
    "s17_mirror_eject_piston": ("mirror", S + "OneWayMirror_Deployed_Piston", None, 20, False, "single",
                                "용기가 터지는 순간, 압력 해제 (BlackMirror.requestEject: 손 조작 완료 또는 용기 직격)",
                                "일방향 거울 압력 해제", "Black Mirror pressure released"),
    "s17_mirror_eject_a": ("mirror", S + "OneWayMirror_Deployed_Explosion", [1], 20, False, "single, layer 1 of 4 (action 471407177)",
                           "유리가 빠지는 순간 (BlackMirror.popDue, 압력 해제 6틱 뒤), 네 층 함께", "일방향 거울 유리 사출", "Black Mirror glass ejected"),
    "s17_mirror_eject_b": ("mirror", S + "OneWayMirror_Deployed_Explosion", [4], 20, False, "single, layer 2 of 4 (action 970502457)",
                           "유리가 빠지는 순간 (BlackMirror.popDue), 네 층 함께", "일방향 거울 유리 사출", "Black Mirror glass ejected"),
    "s17_mirror_eject_c": ("mirror", S + "OneWayMirror_Deployed_Explosion", [2, 5, 7, 9], 20, False, "random of 4 (group 331887938), layer 3 of 4",
                           "유리가 빠지는 순간 (BlackMirror.popDue), 네 층 함께", "일방향 거울 유리 사출", "Black Mirror glass ejected"),
    "s17_mirror_eject_d": ("mirror", S + "OneWayMirror_Deployed_Explosion", [3, 6, 8, 10, 11], 20, False, "random of 5 (group 900717534), layer 4 of 4",
                           "유리가 빠지는 순간 (BlackMirror.popDue), 네 층 함께", "일방향 거울 유리 사출", "Black Mirror glass ejected"),
    # ---- Finka's Adrenal Surge (2026-11-16, siege/AdrenalSurge, client/AbilityClient). Start is a world (S) event at the
    # presser; Loop_Intro then Loop_Main on each player given it, one of each, never restarted while it runs. The set's
    # Stop_S_G_AdrenalineBoost_Loop is a control event with no clip: it is the loops' stop. These three files were first
    # stored (future) and were moved in byte for byte, not converted again (their manifest hashes are the stored ones).
    "s17_adrenal_start": ("adrenaline", S + "AdrenalineBoost_Start", None, 16, False, "single",
                          "서버가 발동을 승인한 순간 한 번, 누른 사람 위치 (AdrenalSurge.press)", "아드레날린 부스트 발동", "Adrenal Surge started"),
    "s17_adrenal_loop_intro": ("adrenaline", S + "AdrenalineBoost_Loop_Intro", None, 12, False, "single, bound to the player (stops when the surge ends)",
                               "효과를 받은 플레이어마다 한 번, 몸에 붙어서 (client/AbilityClient, 종료·사망·라운드 종료·로그아웃·차원 이동 시 정지)",
                               "아드레날린 효과 시작", "Adrenaline kicks in"),
    "s17_adrenal_loop_main": ("adrenaline", S + "AdrenalineBoost_Loop_Main", None, 12, True, "loop bound to the player, after Loop_Intro (stops when the surge ends)",
                              "Loop_Intro가 끝나면 효과가 끝날 때까지 반복, 플레이어당 하나 (client/AbilityClient)", "아드레날린 효과 지속", "Adrenaline pumping"),
}
LOOP_EVENTS = {S + "GDrone_Engine", S + "GDrone_Rotate", S + "ToxicSmoke_Lp", S + "ClusterCharge_Fuse_Lp",
                                 S + "AdrenalineBoost_Loop_Main", S + "AdrenalineBoost_Loop_Intro"}
# the set's gadget names -> folder names (ASCII, and none of the words the audit keeps out of the jar's sound paths)
GADGET = {"파편수류탄": "frag", "코나스테이션": "kona", "충격EMP수류탄": "emp_impact", "철조망": "bwire", "집속탄": "cluster", "재머": "jammer",
          "이동식방패": "shield", "일반드론": "drone", "일방향거울": "mirror", "아드레날린부스트": "adrenaline", "슬레지해머": "sledge",
          "섬광수류탄": "flash", "서마이트차지": "thermite", "브리칭차지": "breach", "방탄판상자": "armor_crate", "독가스": "gas",
          "BreachShield_근접타격_집어넣기": "breach_shield"}
HITS = {"나무 바닥 부숨": "wood_floor", "부술수 있는 석고벽": "drywall", "철 재질 때림": "metal", "강철이 아닌 부술수 없는 벽 때림": "hard_wall"}


def slug(event):
    """Play_F_G_OneWayMirror_Plant -> f_onewaymirror_set ('plant' and 'barbed' are words the audit refuses in the jar)"""
    kind, rest = event[5], event[9:]
    return (kind + "_" + rest).lower().replace("plant", "set").replace("barbedwire", "bwire")


def number(name):
    stem = os.path.splitext(name)[0]
    return HITS[stem] if stem in HITS else stem.split("_")[0]


def convert(src_bytes, loop):
    x, sr = sf.read(io.BytesIO(src_bytes), dtype="float64", always_2d=True)
    ch = x.shape[1]
    m = x.mean(axis=1)
    lead = trail = 0
    if not loop:
        loud = np.where(np.abs(m) > SILENCE)[0]
        if len(loud):
            pad = int(sr * PAD)
            a, b = max(0, loud[0] - pad), min(len(m), loud[-1] + 1 + pad)
            lead, trail = a, len(m) - b
            m = m[a:b]
    return m, sr, ch, lead, trail


def write(path, m, sr):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with sf.SoundFile(path, "w", samplerate=sr, channels=1, format="OGG", subtype="VORBIS") as f:
        for i in range(0, len(m), 1 << 16):      # in blocks: one big Vorbis write has crashed libsndfile before
            f.write(m[i:i + (1 << 16)].astype(np.float32))


def dump(path, d):
    """as the mod's json files are kept: one space of indent, CRLF, no newline at the end (nothing else in them changes)"""
    with open(path, "wb") as f:
        f.write(json.dumps(d, ensure_ascii=False, indent=1).replace("\n", "\r\n").encode("utf-8"))


def main():
    folder = sys.argv[1]
    sel = json.load(open(os.path.join(folder, "선택목록.json"), encoding="utf-8"))
    by_event = {e["original_event_name"]: e for e in sel["events"]}
    # which sounds.json event(s) take each (event, file number)
    use = {}
    for ev, (gadget, source, nums, *_rest) in WIRED.items():
        e = by_event[source]
        for f in e["files"]:
            n = number(os.path.basename(f["file"]))
            if nums is None or n in [HITS.get(k, "%02d" % k if isinstance(k, int) else k) for k in nums]:
                use.setdefault((source, f["file"]), []).append(ev)
    for stale in ("s17", "s17_store"):
        shutil.rmtree(os.path.join(SOUNDS, stale), ignore_errors=True)
    manifest, names = [], {ev: [] for ev in WIRED}
    for e in sel["events"]:
        source, gadget = e["original_event_name"], GADGET[e["gadget"]]
        for f in e.get("files", []):
            raw = open(os.path.join(folder, f["file"].replace("/", os.sep)), "rb").read()
            if hashlib.sha256(raw).hexdigest() != f["wav_sha256"]:
                sys.exit("hash mismatch: " + f["file"])
            loop = source in LOOP_EVENTS
            m, sr, ch, lead, trail = convert(raw, loop)
            events = use.get((source, f["file"]), [])
            n = number(os.path.basename(f["file"]))
            if events:
                status, rel = "wired", f"s17/{gadget}/{slug(source)}_{n}"
            else:
                status = "future" if e["implementation_scope"] == "future" else "candidate"
                rel = f"s17_store/{status}/{gadget}/{slug(source)}/{n}"
            out = os.path.join(SOUNDS, rel.replace("/", os.sep) + ".ogg")
            write(out, m, sr)
            for ev in events:
                names[ev].append("m6s:" + rel)
            path = [p["class"].replace("CAk", "") + ":" + str(p["id"]) for p in f["proof"]["path"][2:]]
            manifest.append({
                "ogg": "assets/m6s/sounds/" + rel + ".ogg", "ogg_sha256": hashlib.sha256(open(out, "rb").read()).hexdigest(),
                "status": status, "sound_events": ["m6s:" + ev for ev in events],
                "rule": [WIRED[ev][5] for ev in events], "plays": [WIRED[ev][6] for ev in events],
                "gadget": e["gadget"], "scope": e["implementation_scope"], "source_event": source, "source_file": f["file"],
                "source_wav_sha256": f["wav_sha256"], "source_pcm_sha256": f["pcm_sha256"],
                "user_label": f.get("user_label") or f.get("user_original_name"), "hirc_path": path,
                "rate": sr, "channels_in": ch, "channels_out": 1, "seconds": round(len(m) / sr, 4), "loop_kept_whole": loop,
                "trimmed_lead_samples": int(lead), "trimmed_trail_samples": int(trail),
            })
    for ev, (gadget, source, nums, *_rest) in WIRED.items():
        want = len(by_event[source]["files"]) if nums is None else len(nums)
        if len(names[ev]) != want:
            sys.exit(f"{ev}: {len(names[ev])} files, wanted {want}")
    missing = [{"gadget": s["gadget"], "events": s["unavailable_play_events"]} for s in sel["summary"] if s["unavailable_play_events"]]
    json.dump({"set": "Claude_M6S_선택17종_통합본/01_사용할_17종_소리", "files": len(manifest),
               "counts": {k: sum(1 for x in manifest if x["status"] == k) for k in ("wired", "candidate", "future")},
               "unavailable_play_events": missing, "entries": manifest},
              open(os.path.join(HERE, "sound17_manifest.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    # sounds.json: the s17_* events, after everything else (which is left exactly as it is)
    sj = os.path.join(RES, "sounds.json")
    snd = json.load(open(sj, encoding="utf-8"))
    snd = {k: v for k, v in snd.items() if not k.startswith("s17_")}
    for ev, (gadget, source, nums, reach, loop, *_rest) in WIRED.items():
        snd[ev] = {"subtitle": f"subtitles.m6s.{ev}", "sounds": [{"name": n, "attenuation_distance": reach} for n in sorted(names[ev])]}
    dump(sj, snd)
    for lang, col in (("en_us", 8), ("ko_kr", 7)):
        lj = os.path.join(RES, "lang", lang + ".json")
        d = json.load(open(lj, encoding="utf-8"))
        d = {k: v for k, v in d.items() if not k.startswith("subtitles.m6s.s17_")}
        for ev, row in WIRED.items():
            d[f"subtitles.m6s.{ev}"] = row[col]
        dump(lj, d)
    c = {k: sum(1 for x in manifest if x["status"] == k) for k in ("wired", "candidate", "future")}
    print(f"{len(manifest)} files: {c}; {len(WIRED)} events")


if __name__ == "__main__":
    main()
