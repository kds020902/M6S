# HoldJob merge: in-game test list

All four holds now run on `siege/HoldJob`. Each should behave exactly as before.

| Action | Start | Finish | Cancel: move / look away | Cancel: hit / item switch / let go | Two players |
|---|---|---|---|---|---|
| Barricade (crouch with the kit at an opening) | Gauge "바리케이드 설치" fills over 3 s, deploy sound | Boards in, "done" message | Walk more than 4.5 from it: gauge flashes red, "cancelled" message, sound cut | Stand up, or switch the item: red, cancelled | Two players deploy on two openings at once, each with their own gauge |
| Wall reinforcement (crouch with the reinforcement at a wooden wall) | Gauge "보강 중" over 2 s, glide to the panel's middle | Steel in | Walk away, or the wood gets shot out: cancelled | Stand up, or switch the item: cancelled | Two walls at once |
| Hatch reinforcement (look down at a hatch, with a rug too) | Gauge "해치 보강 중" | Plate in | As the wall | As the wall | – |
| Breach charge / hard breach / remote charge (hold right click on a wall; on a rug floor too) | Gauge "… 설치" over 1 s / 2 s / 1 s, the placing motion | Charge on the wall | Look off the face: "설치 취소" (chat) | Let go of right click: cancelled; switching item stops the use | Two players on two walls |
| Deployable shield (hold right click on the floor) | Gauge "방패 설치" 0.9 s, sounds at 4/9/14 ticks | Shield up | Walk more than 3 off: "shield_cancelled" | Let go: cancelled | – |
| Shield pick-up (sneak and hold right click on a shield) | Gauge "방패 회수" 1 s, sound halfway | Kit back | Walk more than 4 off, or stand up: red, "pick_cancelled" | Let go of right click (gap > 6 ticks): cancelled; shield destroyed meanwhile: gauge just closes, no message | Two players on two shields |
| Hostage carry (sneak and hold right click) | Gauge "인질 업는 중" 1.5 s | Carried, sound, "carried" message | Walk more than 2.5 off: red, "carry_cancelled" (only if a tick had passed) | Stand up, hit by anyone, change slot or item, let go: cancelled | A second player trying: "busy"; once the first lets go for over 6 ticks, the second takes over |
| Hostage revive (hold right click on the downed hostage) | Gauge "인질 치료 중" 3 s, bleeding paused | Back up at 10 HP, level-up sound | As the carry | As the carry (no sneak needed) | As the carry |

Also check:

- Logging out mid-hold clears it, and nothing is left on the gauge.
- Respawning while someone else holds the hostage behaves as before.
