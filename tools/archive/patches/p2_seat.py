ROOT = 'E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/'


def patch(path, pairs):
    p = ROOT + path
    s = open(p, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        assert n == 1, (path, n, a[:80])
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


patch('rappel/RappelSeat.java', [
(''' * R6's rappel breach: a bounce whose barricade is blown before the contact (a breach charge on it, set off from the
 * rope) turns into BREACH_IN, the same swing up to the contact and then on in through the opening and down inside.''',
''' * R6's rappel breach: a bounce whose barricade is blown before the contact (a breach charge on it, set off from the
 * rope) turns into BREACH_IN, the same swing up to the contact and then on in through the opening and down inside.
 * Off the rope too: R6's vault through a window or a broken-through barricade (siege/Vault), VAULT, 12 ticks: the
 * hands on the frame by VAULT_HANDS (what is left of the barricade breaks), the legs over it by VAULT_OVER, down on
 * the far side.'''),
('''    public static final int CRASH = 0, BOUNCE = 1, START_ABOVE = 2, START_BELOW = 3, CLIMB = 4, LEAN_OUT = 5, BREACH_IN = 6;''',
'''    public static final int CRASH = 0, BOUNCE = 1, START_ABOVE = 2, START_BELOW = 3, CLIMB = 4, LEAN_OUT = 5, BREACH_IN = 6, VAULT = 7;
    public static final int VAULT_TICKS = 12, VAULT_HANDS = 3, VAULT_OVER = 7;'''),
('''    private int contact() {
        return kind() == CRASH ? CRASH_CONTACT : CONTACT;
    }''',
'''    private int contact() {
        return kind() == CRASH ? CRASH_CONTACT : kind() == VAULT ? VAULT_HANDS : CONTACT;
    }'''),
('''    public RappelSeat(EntityType<?> type, Level level) {''',
'''    /** server: what the move does at its contact (VAULT: the hands on the frame) and at its end */
    public void onBreak(Runnable r) {
        onBreak = r;
    }

    public void onDone(Runnable r) {
        onDone = r;
    }

    public RappelSeat(EntityType<?> type, Level level) {'''),
('''            case LEAN_OUT -> LEAN_TICKS;
            default -> CLIMB_TICKS;''',
'''            case LEAN_OUT -> LEAN_TICKS;
            case VAULT -> VAULT_TICKS;
            default -> CLIMB_TICKS;'''),
('''            default -> {                 // CLIMB: FROM at the top of the rope, ENTRY just over the edge, LAND on the roof''',
'''            case VAULT -> {              // FROM where they stand, ENTRY the feet with the hips just over the frame, LAND beyond
                if (k < VAULT_OVER) {
                    float u = k / VAULT_OVER;
                    Vec3 h = from.lerp(entry, Anim.easeInOut(u));
                    return h.with(Direction.Axis.Y, Mth.lerp(Anim.easeOut(u), from.y, entry.y) + 0.12 * Math.sin(Math.PI * u));
                }
                float u = (k - VAULT_OVER) / (VAULT_TICKS - VAULT_OVER);
                Vec3 h = entry.lerp(land, Anim.easeOut(u));
                return h.with(Direction.Axis.Y, Mth.lerp(u * u, entry.y, land.y));
            }
            default -> {                 // CLIMB: FROM at the top of the rope, ENTRY just over the edge, LAND on the roof'''),
('''            case LEAN_OUT -> {          // stooping onto the sill, pitching out head first, then upright on the rope''',
'''            case VAULT -> {             // back on the hands as the legs swing over, upright on the far side
                return 28 * (float) Math.sin(Math.PI * Math.min(1, k / (VAULT_TICKS - 2)));
            }
            case LEAN_OUT -> {          // stooping onto the sill, pitching out head first, then upright on the rope'''),
('''            case LEAN_OUT -> {          // looking down over the sill as you go out, then level on the rope
                return k < OVER ? 14 * Anim.easeOut(k / OVER) : 14 + 10 * (float) Math.sin(Math.PI * (k - OVER) / (LEAN_TICKS - OVER))
                        - 6 * (k - OVER) / (LEAN_TICKS - OVER);
            }''',
'''            case LEAN_OUT -> {          // looking down over the sill as you go out, then level on the rope
                return k < OVER ? 14 * Anim.easeOut(k / OVER) : 14 + 10 * (float) Math.sin(Math.PI * (k - OVER) / (LEAN_TICKS - OVER))
                        - 6 * (k - OVER) / (LEAN_TICKS - OVER);
            }
            case VAULT -> {             // down at the hands on the frame, level going over, a dip as the feet land
                return k < VAULT_HANDS ? 16 * Anim.easeOut(k / VAULT_HANDS)
                        : 16 * (1 - Anim.easeInOut((k - VAULT_HANDS) / (VAULT_TICKS - VAULT_HANDS)))
                        + 7 * (float) Math.sin(Math.PI * Mth.clamp((k - VAULT_OVER) / (VAULT_TICKS - VAULT_OVER), 0, 1));
            }'''),
])
patch('rappel/Rappel.java', [
('''    private static boolean isBleeding(Player p) {''',
'''    public static boolean isBleeding(Player p) {'''),
])
patch('siege/Deploys.java', [
('''    static List<BlockPos> opening(ServerLevel level, BlockPos start, Direction.Axis axis) {''',
'''    static List<BlockPos> opening(net.minecraft.world.level.BlockGetter level, BlockPos start, Direction.Axis axis) {'''),
])
print('ok')
