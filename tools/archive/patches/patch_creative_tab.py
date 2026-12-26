"""One-off: the mod's own creative tab (m6s:main, "M6S 시즈 장비") with every item in a map maker's order; out of the
vanilla tabs."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "M6S.java", [
    ("""import net.minecraft.core.Registry;
""", """import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
"""),
    ("""import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
""", """import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
"""),
    ("""    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MODID);
""", """    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MODID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    /** everything of the mod in its own creative tab (and in no vanilla one), in Siege.creativeOrder() */
    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.m6s.main"))
            .icon(() -> new ItemStack(Siege.BREACH_CHARGE.get()))
            .displayItems((params, out) -> Siege.creativeOrder().forEach(i -> out.accept(i.get())))
            .build());
"""),
    ("""        SOUNDS.register(bus);
        bus.addListener(this::attributes);
        bus.addListener(this::creativeTab);
""", """        SOUNDS.register(bus);
        TABS.register(bus);
        bus.addListener(this::attributes);
"""),
    ("""    private void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(Siege.HOSTAGE_EGG);
        } else if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) {
            Siege.BLOCK_ITEMS.forEach(event::accept);
        } else if (event.getTabKey() == CreativeModeTabs.COMBAT) {
            Siege.gadgets().forEach(event::accept);
        }
    }

""", ""),
])
patch(J + "siege/Siege.java", [
    ("""    public static List<RegistryObject<Item>> gadgets() {""",
     """    /**
     * The M6S creative tab: the attackers' gadgets, the defenders', the hostage, the breakable walls and floors, the
     * solid walls (look-alikes, two-faced outer walls, the gate and the front door), then the rest that goes on a map
     * (barricade, reinforced wall, and whatever block comes later). The deployable shield goes down from its kit.
     */
    public static List<RegistryObject<Item>> creativeOrder() {
        List<RegistryObject<Item>> out = new ArrayList<>(List.of(BREACH_CHARGE, HARD_BREACH, CLUSTER_CHARGE, DRONE_ITEM, RAPPEL,
                REINFORCEMENT, BARRICADE_KIT, SHIELD_KIT, PROXIMITY_MINE, HOSTAGE_EGG));
        Map<String, RegistryObject<Item>> blocks = new LinkedHashMap<>();
        BLOCK_ITEMS.forEach(i -> blocks.put(i.getId().getPath(), i));
        List<String> order = new ArrayList<>(List.of("drywall_white", "drywall_cream", "drywall_sage", "drywall_blue", "siding_white",
                "siding_blue", "wallpaper_red", "wallpaper_green", "brick_wall", "cinder_wall", "concrete_wall", "floor_oak", "floor_walnut",
                "wood_hatch"));
        order.addAll(List.of(SOLID));
        order.addAll(List.of(OUTER));
        order.addAll(List.of("gate_panel", "front_door"));
        for (String id : order) {
            RegistryObject<Item> i = blocks.remove(id);
            if (i != null) {
                out.add(i);
            }
        }
        out.addAll(blocks.values());
        return out;
    }

    public static List<RegistryObject<Item>> gadgets() {"""),
])
patch(ROOT + "tools/make_siege_assets.py", [
    ('''    "key.categories.m6s": ("M6S", "M6S"),''', '''    "key.categories.m6s": ("M6S", "M6S"),
    "itemGroup.m6s.main": ("M6S Siege gear", "M6S 시즈 장비"),'''),
])
print("creative tab patched")
