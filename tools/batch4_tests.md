# Interact key (F) and unlimited barricades: in-game checks

Nothing here has been run in game. Net channel version 17: client and server need the same jar.
Where batch3_tests.md says a deploy or a pick-up is done by crouching, by Tab or by sneak + right click, inside the hostage mode this list replaces it.

## The key

1. Options, Controls, M6S: "상호작용 (인질전)" is there, unbound. In the hostage mode (tag `hs_in` or `hs_tour`) with the Siege key profile on it is F, the gold chat line names it, and vanilla's hand swap on F does nothing. Leaving the mode it is unbound again.
2. Outside the mode (another world, the hub) F swaps hands as always and the key does nothing, even if you bind it.
3. With `"siegeControls": false` the key is whatever you bind it to; the gold line says to bind it. Bound, everything below works the same.
4. Whenever the key would do something, a small box at the bottom centre says what, with the key's name: "[F] 바리케이드 설치" and so on. It fades out when you look away, hides while a gauge is up, and sits one line higher when the rappel prompt shows too.
5. Tapping F does nothing lasting: every action is a hold with the shared gauge, and letting go cancels it (red flash).

## Barricades (unlimited)

6. As a defender (tag `hs_def`), on the map tour, or in creative, facing a 2- or 4-wide doorway or window from inside with any item (or none) in the hand: prompt "[F] 바리케이드 설치"; holding F 3 s puts the barricade up, with the same ghost, nail gun and sound as before. No `m6s:barricade_kit` is needed and none is used. Do it ten times in a row.
7. With a gun in the hand: in first person the bare arms do the barricade and the gun is not drawn over them; in third person the arms do the barricade motion (this is new, check both).
8. An attacker (tag `hs_att` only) sees no prompt at a doorway and F does nothing there.
9. A 3-wide doorway: F shows "이 문·창문엔 바리케이드를 칠 수 없어요 …" once a second, nothing starts. A doorway that already has one: the remove prompt instead (from the room side).
10. Letting go of F, or walking more than 4.5 blocks off, cancels: the ghost goes, the sound stops.
11. Crouching in the mode with the barricade kit in the hand does nothing any more. Right-clicking a block with the kit shows the hint that names the interact key.
12. Not in the mode (creative in another world): crouch with the kit in the hand still puts one up and uses the kit, exactly as before.

## Removing a barricade

13. A defender (or tour, creative) on the room side of a standing barricade: "[F] 바리케이드 철거"; holding F 1 s runs the crowbar and tears it down. Letting go before the break cancels; after the break it finishes by itself.
14. In the mode Tab at a barricade no longer pries and no longer hides the player list: Tab is the rappel's alone (and the player list otherwise).
15. Not in the mode: Tab still pries, with its old prompt.

## Reinforcing

16. With at least one `m6s:reinforcement` anywhere in the inventory (not in the hand), looking at a breakable wooden wall: "[F] 벽 강화 (남은 N)"; holding F 2 s reinforces the panel, with the same glide to the panel's middle, ghost and sound. One reinforcement leaves the inventory when it locks, none if cancelled. The prompt's count goes down by one.
17. Looking down at a hatch: "[F] 해치 강화 (남은 N)", same.
18. With none left, as a defender: no prompt, and F at such a wall says "보강판이 없어요" and starts nothing. Creative: the prompt shows "∞" and nothing is taken.
19. First person with a gun in the hand: bare arms from the start, the gun not drawn; third person: the reinforce arm motion.
20. A wall with a hole broken in it: F still reinforces it (the server knows the hole) though the prompt may not show there; tell me if that is confusing.
21. Crouching with the reinforcement in the hand does nothing in the mode; not in the mode it works as before.

## Hostage

22. Whoever may carry (the attacking side, or anyone when `#hs_att` is 0) looking at the tied or dropped hostage within 2.5 blocks: "[F] 인질 업기"; hold 1.5 s (gauge "인질 업는 중"), no crouch. The line after it says "[F] 1.5초 누르기 = 내려놓기".
23. Carrying: "[F] 인질 내려놓기" stays up; holding F 1.5 s (gauge "인질 내려놓는 중") puts it down in front. Crouching for any length of time no longer drops it in the mode. F does nothing else while carrying.
24. Hostage downed: "[F] 인질 치료", hold 3 s. Looking away, letting go, being hit or switching item cancels.
25. A defender in a real round sees no hostage prompt and F does nothing on it.
26. Sneak + right click (carry) and right click (revive) on the hostage still work as before. Two players cannot hold it at once: the second gets "다른 사람이 인질을 돌보고 있어요".
27. Not in the mode: carrying is put down by the 1.5 s crouch as before.

## Downed teammate (PlayerRevive)

28. A teammate (same scoreboard team) bleeding out, looked at within 3 blocks: "[F] 팀원 살리기". Holding F fills "팀원 살리는 중" over what is left of PlayerRevive's own revive time (5 s from zero) and the teammate gets up when it is full; their own screen shows PlayerRevive's progress moving.
29. Letting go or looking away stops it at once: the teammate's progress stops (it keeps what it had), and holding again goes on from there with a shorter gauge.
30. An enemy who is down gives no prompt and F does nothing. PlayerRevive's own right click on a downed player still works as it did.
31. Two teammates holding F on the same player: twice as fast (PlayerRevive's rule); their gauges are then cut short and close as done when the player gets up.

## Picking gadgets back up

32. A deployable shield, looked at within 3 blocks, as a defender, on the tour or in creative: "[F] 회수"; hold 1 s (gauge "방패 회수"), no crouch; it folds away and the kit comes back. Its placer can do it even as an attacker (the prompt does not show for them; the key still works).
33. A trap (ours, the tagged claymore) and a signal disruptor: the same, with their own gauges. An attacker gets no prompt on the defenders' ones and F does nothing. (A defender's client can't tell our trap from a plain Superb Warfare claymore, so the prompt shows on both; F only works on ours.)
34. Your own drone on the floor: "[F] 회수", hold 1 s (gauge "드론 회수"), the drone item comes back. Someone else's drone: nothing.
35. The proximity mine has no pick-up (it never had): F does nothing on it.
36. Sneak + hold right click on shield, trap and jammer, and sneak + right click on the drone, still work.

## Order and exclusions

37. A downed teammate lying in a doorway you could barricade: looking at them gives the revive, looking past them at the frame gives the barricade.
38. Standing at a barricaded doorway on the room side: the remove prompt, not the deploy one.
39. On the rope, on a vault or window entry, driving a drone, mid hammer swing, while using an item (a charge held to a wall), or bleeding out: no prompt and F does nothing.
40. While one of these runs, pressing other things does not start a second one; after it ends the key has to be let go and pressed again for the next.
41. Leave the mode in the middle of a hold (round end): it cancels at once. Log out in the middle of one and back in: no gauge is left on the screen, and a half-revived teammate has no helper left on them.
42. Kill the hostage, the drone, the jammer or break the shield while someone holds F on it: their gauge closes within a second and nothing else happens.
