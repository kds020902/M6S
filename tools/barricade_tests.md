# R6 barricade: in-game checks

Part 1 covers the look, where it goes, and how it takes damage. Part 2 is the vault, part 3 the Tab pry-off.

## Look (`tools/barricade_preview.png` is the flat preview)

1. A door, 2 x 3 or 4 x 3 (the house's doors are 3 tall; barricades only come 2 or 4 wide): four olive boards per cell, a 0.25-block gap at the floor, and a thin yellow strap down each side (about 10 % of the width, 1.6 px on a 1-wide door) with small rivets and two small buckles. One yellow X sits centred on the panel at mid-height. It's about square (1 : 1.1, a little taller than wide), 70 % of the panel's width, never taller than 45 % of its height, with soft spray edges. Both faces should look like this.
2. A window, 2 x 2 or 4 x 2: the same, but the panel runs on half a block (two boards) under the sill on the room side. The straps run down over that skirt, and the X is centred on the window plus skirt. The glass stays in the window. When the bottom board is knocked out, the skirt goes with it.
3. 4 wide: one X in the middle of the whole barricade, not one per block, still near-square and capped at 45 % of the height. Straps only on the outer edges, 10 % of the width.
4. The deploy ghost, the kit icon, the kit in hand and the barricade block item all show the new look.
5. From outside, the straps run out onto the wall beside the opening, nailed on.

## Placement

6. Inside a room, face a door one or two blocks away and crouch. The barricade goes up on your side, flush against the doorway. The doorway itself stays empty. It takes 3 s with the gauge.
7. Standing right against the doorway, you get pushed back a little, off the panel.
8. A window: the glass stays, and the panel goes behind it on the room side.
9. A 1-wide (or 3-wide) opening shows "이 문·창문엔 바리케이드를 칠 수 없어요 (2칸·4칸 폭만 돼요)". An opening with something in front of it on the room side (a chair, a stair) shows "문이나 창문 앞을 물건이 막고 있어요". One that already has a barricade shows "이미 바리케이드가 있어요".
10. A drone drives under a door barricade. A player can't get through, crouching included.

## Damage

11. Pistol or rifle: each shot chips the board it hits. A board drops after 2–3 hits, with the break sound. About 20 rounds clear a door. Boards past half their hit points show holes you can see through.
12. Shotgun up close: a couple of shells take most or all of it.
13. Melee (knife, gun bash, punch): the board you hit and the nearer row next to it come off right across the barricade. The third melee hit takes everything that's left.
14. Breach charge, grenade, cluster bomblet, proximity mine: every board goes at once. A soft breach on a window's glass also takes the barricade behind it.
15. Fully destroyed: only the two straps hang on the frame, and you can walk straight through. A new barricade can go up over them.
16. Once the bottom row's two lowest boards are gone (above a door's gap), or half the boards are gone, looking at it shows "뚫린 바리케이드". Sprinting or jumping into it breaks what's left.

## Rappel

17. At a barricaded window that still holds: the glass bursts, your feet hit the boards, and you bounce back onto the rope ("바리케이드가 막고 있어요").
18. With the lower boards knocked out: you crash in, and what's left of the boards goes.
19. A soft breach on the glass, set off mid-swing: you swing on in (BREACH_IN).
20. You can't lean out of a window that has a barricade in front of it on the room side.

## Datapack (after the pv/ update)

21. AI fort doors: barricades on the defended side, right placement, door gap.
22. Zombie windows: the boards come off one row at a time as `pve_b` drops.
23. Round restart: last round's barricades and straps are cleared before the new ones go up.

## Vault (part 2)

24. Barricaded door with the lower boards knocked out (or half its boards gone): stand up close facing it and press Space. You go through in 0.6 s: hands on the frame, legs over, landing on the other side. What's left of the boards breaks with the break sound when your hands land on it; the straps stay. Works from both sides and for both teams.
25. A window with its glass broken and no barricade (or a broken-through one): Space up close vaults over the sill, from inside out and from outside in (sill no higher than about 1.3 blocks).
26. A full barricade, a window with glass in it, an open doorway, a 2F window with a big drop outside: Space is a normal jump.
27. Up close to something you can vault, you see "[Space] 넘어가기".
28. First person: both bare hands come down onto the frame and slide down out of sight as you go over, and the view dips. Third person: arms forward and down, then back, body leaning back, legs out in front.
29. Holding Shift during the vault doesn't get you off it. Getting hit finishes it at once.

## Tab pry-off (part 3)

30. As a defender (tag hs_def, or creative), stand on the room side facing your barricade within about 2 blocks. The bottom prompt reads "바리케이드 철거 (Tab 꾹)", and the rappel prompt doesn't show there.
31. Hold Tab (1 s gauge "바리케이드 철거"). The crowbar comes up, and by 0.45 s its hook is over the barricade's real top edge on the room side, with a clank; a 2-tall door and a window are at different heights. From 0.45 to 0.75 s comes one hard yank down with both hands, the body leaning back and down. At 0.75 s the whole barricade bursts off (m6s:barricade_break, lots of olive board pieces thrown into the room and scattered on the floor; the straps stay), then the arms come back down. First person: the view goes up to the hook, the hands go up out of view, then get yanked down past the bottom of the screen. Third person: arms overhead, then pulled down.
32. Let go of Tab, look away or walk off before the break (0.75 s): the gauge flashes red and "바리케이드 철거 취소" shows. The barricade stays as it was.
33. As an attacker, or from the outside: no prompt (outside), or "바리케이드는 수비팀만 철거할 수 있어요" (attacker inside).
34. The player list doesn't open while Tab is the pry's.
35. Rappel hook-on with Tab still works everywhere else.
36. The zombie windows' 1 x 2 displays (part 37 below, 38 above) look as before.
