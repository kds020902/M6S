# Breaching hammer, signal disruptor, lean and Siege keys: in-game checks

Nothing here has been run in game. Net channel version 16: client and server need the same jar.

## Breaching hammer (part A)

Item: `m6s:sledgehammer` (durability 25), in the M6S creative tab after the cluster charge.

1. In the hand it looks like a sledgehammer (handle, yellow shaft, dark head), in first person at the lower right, in third person carried tipped forward and up. The inventory icon is flat.
2. Left click swings it: about half a second, up over the shoulder and down, in first person and for other players. Holding the button gives one swing; a second click during the swing does nothing. No block cracks and no vanilla punch ever happens with it, in adventure, survival or creative.
3. Soft wall (drywall, wallpaper, siding), hit while standing and looking level: the hit block, the one beside it on the side you aimed at, and the row above go: a hole 2 wide and 2 high, one block up, that Space vaults through.
4. Same wall, aimed a little lower (the lower half of the block at chest height, or the bottom row): the hole is on the floor and you walk through it.
5. Aim near the left edge of a block, then near the right edge: the second column is on that side each time. Next to a post, a solid wall or the ceiling the hole goes the other way instead, and stays inside the breakable wall.
6. Wooden floor (also hit from below, as a ceiling): 2 x 2 of boards go and the joists stay, exactly as under a charge. A rug on them goes with them.
7. Hatch (2 x 2, 3 x 3, single): the whole hatch in one hit. A reinforced hatch only clangs.
8. Barricade: every board at once with the break sound, pieces thrown away from you, the straps left. Works from either side.
9. Deployable shield: gone in one hit (my call, as in R6: tell me if it should only clang).
10. Reinforced wall, concrete, brick, cinder block, the solid inner walls, outer walls, the gate and front door, bare joists: a metal clang and sparks, nothing breaks.
11. Durability: each hit on any of 3 to 10 costs 1, the clang too. A swing in the air, at a player, at window glass or at a vanilla block costs nothing. The hammer breaks after 25.
12. Window glass: one hit shatters the pane (then the barricade behind it takes the next).
13. A player or mob in reach (2.5 blocks) takes 12 damage before armour once per swing, with a little knockback; a teammate takes what the team's friendly-fire rule allows. A drone, a proximity mine, an enemy's breach charge on a wall and an enemy's signal disruptor go in one hit.
14. Furniture right in front of or behind the opened cells goes with them, and paintings on those cells.
15. On the rope: swinging works, on the wall or window in front (glass first, then the barricade's boards). On a vault or a window entry, driving a drone, or while a barricade or reinforcement goes up, the click does nothing.
16. Placeholder sounds: a swoosh at the start, a wood crack on a hit, an iron-door clang on steel.

## Signal disruptor (part B)

Item: `m6s:jammer` (stack 2), in the creative tab after the proximity mine. Entity: `m6s:jammer`. Two players on different scoreboard teams are needed for most of this; alone, `/summon m6s:jammer ~ ~ ~` makes one that jams everybody's drones.

17. Hold right click on a floor top: the gauge "신호 교란기 설치" fills in 1 s and a small grey box with four aerials sits where you aimed, turned the way you face, with a blue lamp blinking. Letting go or walking 3 blocks off cancels. From the rope it's refused.
18. Close to it there is a quiet hum (out to about 8 blocks).
19. The placer and their team see a faint blue ring on the floor 2.25 blocks round it once they are within 6 blocks. The other team never sees the ring.
20. An enemy drone driven to within 2.25 blocks (also through a wall, or from the floor above or below): it stops, the camera turns to heavy static with "신호 방해" blinking, WASD and Space do nothing.
21. In the static, a left click hold and the ping key are refused with "신호 방해 · 여기서는 스캔과 핑을 쓸 수 없어요". Sneak still returns to the body and the drone key still switches to the other drone.
22. A drone of the placer or of the placer's team drives through the field untouched.
23. A dead attacker spectating a jammed teammate's drone sees the static too.
24. Break the jammer, pick it up, or `kill @e[type=m6s:jammer]`: the drone drives again and the picture is back within a tick. A drone that was jammed keeps nothing of it.
25. A jammed attackers' drone looking at the hostage does not set `#hs_spot`.
26. An enemy destroys it with one bullet (TACZ) or one melee hit: sparks, a switch-off sound, gone. The placer's own team's bullets and hits do nothing. Any explosion destroys it, a breach charge's blast only with a clear line to it.
27. Placer, a defender (tag `hs_def`) or creative: sneak and hold right click on it for 1 s (gauge "신호 교란기 회수") and the item comes back. An attacker sees "다른 팀 교란기는 주울 수 없어요".
28. Breach charges, hard breaches and cluster charges inside a field still go off as before (`Jammer.JAM_CHARGES` is false).

## Lean (part C)

Only with the tag `hs_in` or `hs_tour`.

29. Enter the hostage mode or its tour: within a quarter of a second one gold chat line lists the Siege keys, and (first time in a session only) a grey line lists the mappings switched off for the duration.
30. Hold Q: the view slides about 0.4 blocks to the left and tilts, over a fifth of a second. Hold E: to the right. Both, or neither: upright. Check that Q really is left and that the tilt looks like leaning that way; if either is mirrored, tell me which.
31. Stand with a wall close on one side and lean into it: the view stops short of the wall and never shows its inside. Lean round a doorframe: you see past it with most of your body behind it.
32. No lean while sprinting, on the rope, vaulting, driving a drone, carrying the hostage, prone, or with a screen or chat open. Starting any of those while leaning stands you up.
33. Bullets: lean right round a corner so that the crosshair is clear of the wall but your body is not, and fire: the shot goes where the crosshair is, not into the corner. Other players see the tracer start beside your head.
34. Another player (and yourself in F5): the upper body tilts to that side from the hips and the feet stay put. If the legs swing out to the other side or tilt twice as far, Not Enough Animations is not taking our leg fix: tell me.
35. The hitbox does not lean: a leaning player is still hit where they stand, and their head peeking round a corner cannot be hit there.
36. The ping and the hammer start from the leaning view. Gadgets put on with right click (charges, shield, jammer) still use the upright eye, so while leaning they land about 0.4 to the side of the crosshair.
37. Leave the mode: leaning stops at once and the lean keys do nothing.

## Siege key profile (part C)

38. In the mode: Left Shift sprints (ParCool's fast run too), C crouches, Left Ctrl goes prone (ParCool's crawl), Z pings, 5 reconnects to the drone or goes to the next one, V is still TACZ's melee and scope zoom, I opens the inventory, E and Q only lean, nothing drops the held item, Tab is still the rappel.
39. Things on those keys that are switched off meanwhile, as expected from the instance's options.txt of 2026-11-10 (the grey chat line names what really was): TACZ's attachment refit (Z), hotbar slot 5, the killstreak keys on 5, Z and C, Xaero's enlarge-minimap (Z), the Superb Warfare vehicle keys on Left Shift, Left Ctrl and C, ParCool's hide-in-block (C), vanilla's save-toolbar (C). TACZ's zoom and the other mappings that already shared V with TACZ's melee stay.
40. Crouch actions follow C: barricade and reinforcement go up while crouching, the hostage is carried with C + right click, shields and traps are picked up with C held. The hints say C.
41. On the rope: C flips upside down and back and never drops. Holding Left Shift + S is the fast drop (upside down in first person: Left Shift + W). The rope's prompt names it as the sprint key + the back key. Space still crashes in, Tab still lets go. With the profile off (flip on C, sneak on Left Shift) sneak is the fast drop as before.
42. Driving a drone: C returns to the body; the bottom hint shows the keys as they are bound now.
43. Leave the mode (lobby, the match ending, the tour's leave trigger): Options, Controls shows every binding exactly as it was before, including ones on a mouse button or with a modifier, and `config/m6s-keys-saved.json` is gone.
44. Quit to the title screen while in the mode: the same.
45. Close the game window (or kill it) while in the mode, then start it again: at the title screen the bindings are already the old ones and the saved file is gone. `logs/latest.log` has "M6S: the game ended with the Siege key profile on".
46. Change a video setting from the pause menu while in the mode (that saves options.txt), leave the mode: the bindings are still the old ones.
47. Set `"siegeControls": false` in `config/m6s-client.json` and enter the mode again (no restart): no binding changes, a gold line says the profile is off, and the lean works on whatever "왼쪽으로 기울이기" / "오른쪽으로 기울이기" are bound to. With them still on Q and E the vanilla drop and inventory fire as well: bind them elsewhere.
48. Outside the mode Q drops and E opens the inventory as always; Controls shows Q and E in red because the lean mappings share them.
49. `logs/latest.log` has one "M6S Siege keys: <mapping> <old> -> <new>" line per changed binding when the profile goes on and one "back to" line when it goes off.
