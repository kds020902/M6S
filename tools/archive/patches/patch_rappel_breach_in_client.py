"""One-off (group 3): the clients treat a BREACH_IN seat as going in (the rope let go, the crouch on landing)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "client/RappelClient.java", [
    ("boolean entering = e != null && e.getVehicle() instanceof RappelSeat seat && seat.kind() == RappelSeat.CRASH;",
     "boolean entering = e != null && e.getVehicle() instanceof RappelSeat seat && seat.entering();"),
    ("""            if (seatKind == RappelSeat.CRASH) {
                crouch = 12;                // landed inside""", """            if (seatKind == RappelSeat.CRASH || seatKind == RappelSeat.BREACH_IN) {
                crouch = 12;                // landed inside"""),
    ("if (p.getVehicle() instanceof RappelSeat seat && seat.kind() == RappelSeat.CRASH && seat.progress(pt) > 0.72f) {",
     "if (p.getVehicle() instanceof RappelSeat seat && seat.entering() && seat.progress(pt) > seat.through()) {"),
])
patch(J + "client/RappelSound.java", [
    ("if (p.getVehicle() instanceof RappelSeat seat && (seat.kind() == RappelSeat.CRASH || seat.kind() == RappelSeat.BOUNCE)) {",
     "if (p.getVehicle() instanceof RappelSeat seat && seat.swing()) {"),
])
print("rappel breach-in client patched")
