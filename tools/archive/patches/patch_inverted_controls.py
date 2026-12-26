"""One-off (user bug: upside-down rappel controls still mixed up). A/D followed h.inverted(), so in third person
(nothing turned round) they were reversed; they now follow the turned screen like W/S, the mouse and the HUD. A strafe
held across a turn-over starts again from the screen as it is now. The server's set-down teleport just after a
start's seat is not taken for a mouse turn (it was mirrored the wrong way)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("client/RappelClient.java", [
    ("""    private static void mirrorTurns() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !screenTurned()) {
            mirroring = false;
            return;
        }""", """    private static void mirrorTurns() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        // just off a seat the server sets the player down (a teleport with its rotation): that is no mouse turn
        if (p == null || !screenTurned() || mc.level == null || mc.level.getGameTime() - seatEnd <= 3) {
            mirroring = false;
            return;
        }"""),
    ("""        if (Math.abs(strafe) < 0.1) {
            way = 0;
        } else if (way == 0) {
            Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
            double d = new Vec3(look.z, 0, -look.x).dot(cur.tangent()) * (h.inverted() ? -1 : 1);
            way = (strafe > 0 ? 1 : -1) * (d >= 0 ? 1 : -1);
        }""", """        boolean turned = screenTurned();
        if (Math.abs(strafe) < 0.1 || turned != wayTurned) {   // let go, or the screen turned over under the key: start again
            way = 0;
        }
        if (Math.abs(strafe) >= 0.1 && way == 0) {
            // A = the screen's left: the player's left, or with the view rolled over (first person, upside down) their right
            Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
            double d = new Vec3(look.z, 0, -look.x).dot(cur.tangent()) * (turned ? -1 : 1);
            way = (strafe > 0 ? 1 : -1) * (d >= 0 ? 1 : -1);
            wayTurned = turned;
        }"""),
    ("""    /** +1 / -1: which way round the wall the held strafe key goes; 0 when none is held */
    private static int way;""", """    /** +1 / -1: which way round the wall the held strafe key goes; 0 when none is held */
    private static int way;
    /** the screen was turned over when `way` was worked out */
    private static boolean wayTurned;"""),
])
print("inverted controls patched")
