# Gadgets and match flow: in-game checks

## Gas grenade (part 1)

Item: `lrtactical:throwable{ThrowableId:"m6s:gas_grenade"}`, in the M6S creative tab after the proximity mine.

1. It throws and looks like the pack's smoke grenade, tinted yellow, with the same hand animation.
2. It bounces off walls and breaks on the first floor it lands on, with the pack's smoke start sound. If it never lands, it goes off in the air after 1.8 s.
3. A yellow cloud grows over 2 s to about the normal smoke's size (5 across, 4 up) and lasts 10 s, with the pack's smoke loop, then the end sound.
4. In the gas you lose 1.5 HP a second, armour or not, with no knockback. Teammates are hurt too. The thrower, the hostage and drones aren't.
5. A wall or shut door stops it. Open doors, holes and the gap under a door barricade let it through. A full barricade stops it. Blowing a hole mid-cloud lets it spread through within a second.
6. A death in the gas reads "… 독가스에 질식했습니다".

## Trap (part 2)

Item: `m6s:trap`, in the creative tab after the proximity mine.

7. Hold right click on a floor top: the gauge "설치형 폭탄 설치" fills in 1 s and the SBW claymore appears on the floor, facing the way you look. Letting go, or moving more than 3 blocks off, cancels. From the rope it's refused.
8. After its 2 s arming, an enemy walking into its zone sets it off with SBW's particles and sound. Standing in the centre, you lose 8 HP of 20 whatever the armour, less further off, nothing past 4 blocks or behind a wall.
9. Your own team and the placer don't set it off. Neither do the hostage or drones. Someone crouching doesn't either (SBW's own trigger, kept as it was).
10. SBW's own `superbwarfare:claymore_mine` still hits as hard as before.
11. Shooting it, or a breach charge near it, only pops it with no damage.
12. Placer, defender or creative: sneak and hold right click on it for 1 s (gauge "설치형 폭탄 회수"): the item comes back. Anyone else sees "다른 팀 폭탄은 주울 수 없어요".

## Drone scan and pings (parts 3 and 4a)

13. Ping key (`key.m6s.ping`, middle mouse by default, rebindable in Controls under M6S): pings what you look at, up to 96 blocks, once a second. Your whole team gets a marker with its distance, through walls, for 5 s, with a short sound, and the other team gets nothing. On an enemy (or a monster) it's red and follows them; on a spot, a teammate or the hostage it's yellow.
14. Outside creative, middle mouse no longer picks a block. In creative, pick block still works.
15. Driving a drone, the ping key pings from the drone's camera.
16. Drone: a left click no longer marks at once. Hold it for 1 s (gauge "스캔 중") with an enemy or the hostage under the crosshair: a ping appears for the whole team, red on an enemy, yellow on the hostage. Releasing, or looking away from the start (about 13°) while nothing is under the crosshair, cancels. With nothing under it at the end: "감지된 대상 없음".
17. Scanning the hostage as attackers sets `#hs_spot` to 1, and the camera's own sight of the hostage still does too. `#hs_drones` still counts.

## Round HUD (part 4b)

18. Only in the hostage mode (`#running` 1, `#mode` 3 or 4, `#hs_phase` 1 to 3, players tagged `hs_in`), top centre: the time; "준비 · 2라운드", "교전 · 2라운드" or "2라운드 종료"; red rounds won on the left, blue on the right; a small figure per player, grey once dead (the AI's pillagers in mode 4); 공격/수비 on each side; and under it "인질: 안전 / 이송 중 / 떨어짐 / 쓰러짐 / 사망".
19. The time turns red in the action phase's last 30 s.
20. The datapack's boss bar is hidden while the HUD shows. In other modes nothing shows and boss bars are as before.

## Kill cam and spectating (part 4c)

21. Killed in the hostage mode: 3 s on the killer's view, with "처치: 이름" and the weapon low on the screen, or the charge, trap or gas by name.
22. Then you watch a living teammate ("관전: 이름 (1/3)"). Left click goes to the next one, right click to the one before. Sneak doesn't drop the view. When the one you watch dies, it moves on to the next.
23. Attackers also get their team's drones in the list ("이름의 드론 (2/3)").
24. Nobody left: "관전할 대상이 없어요" and normal spectator at the viewing spot.
25. Next round: the gamemode change brings you back to your own view and the strip goes.

## Footsteps (part 4d)

26. Another player's steps reach you in the world with Sound Physics' reverb and muffling: sprint out to 20 blocks, walk out to 16, crouch out to 6 and nearly silent.
27. Each surface sounds its own: wood floors, joists and steel, carpet, stone, glass, grass and gravel.
28. Through drywall they stay clear, through concrete or reinforced steel they're heavily muffled (after the occlusion lines are in).
29. Your own steps are unchanged, and you never hear another player's step twice.
