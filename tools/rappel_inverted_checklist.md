# Rappel controls: upright vs. upside down

"Turned" means hanging upside down in first person, with the view rolled 180°. Upside down in third person uses the upright controls, because the camera isn't rolled.

| Input | Upright (or upside down in third person) | Turned (upside down, first person) |
|---|---|---|
| Mouse left/right | Normal turn | Mirrored, so the picture moves with the hand (`mirrorTurns`, every tick and every frame). Not mirrored while on a seat, or for the first 3 ticks after one ends (the server's set-down teleport) |
| Mouse up/down | Normal | Mirrored (look up = toward the screen's top) |
| W | Up the rope (roof) | Toward the screen's top = down the rope (ground) |
| S | Down the rope (ground) | Toward the screen's bottom = up the rope (roof) |
| A | Along the wall to the player's left | Screen-left = the player's right |
| D | Player's right | Screen-right = the player's left |
| Shift | Fast drop (always toward the ground) | Fast drop (ground; the screen's top) |
| Sprint | Faster | Faster |
| Space | Swing in through the window in front | Same (the hang turns upright first) |
| HUD | "[Tab] 놓기 · [C] 거꾸로 · …" | "[W] 내려가기 · [S] 올라가기 · …", with the keys taken from the same rule (`screenTurned`) |

Ways into the upside-down state, all ending in the same `screenTurned()` state:

- **C flip:** the server flips the hang and syncs it; the view rolls at once.
- **Roof start, START_ABOVE:** the server flips the hang at tick 6 of the seat. While on the seat, the seat's camera draws the 0→180° roll, and no controls apply (the player rides the seat). Turned controls start when the seat ends.
- **Aimed-from-above start:** also a START_ABOVE seat, so the same as the roof start.

A strafe key held through a turn-over starts again from the new screen, so it never keeps the old direction.
