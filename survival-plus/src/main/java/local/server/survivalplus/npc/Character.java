package local.server.survivalplus.npc;

import local.server.survivalplus.core.Items;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One villager from characters.yml. */
record Character(String id, String name, String title, String color, List<String> outfits, int home, boolean recruitable,
                 List<String> likes, List<String> loves, List<ShopEntry> shop, List<Quest> quests, Map<String, Node> dialogue) {

    record ShopEntry(String item, int amount, long price) {
    }

    record Quest(String id, String type, String target, int amount, boolean take, String text, String done,
                 long coins, int friendship, List<String> items, String achievement) {
    }

    record Option(String text, String go, String action, int min) {
    }

    record Node(String text, List<Option> options) {
    }

    String display() {
        return color + name;
    }

    static Character load(String id, ConfigurationSection s) {
        List<ShopEntry> shop = new ArrayList<>();
        for (Map<?, ?> m : s.getMapList("shop")) {
            shop.add(new ShopEntry(str(m, "item"), num(m, "amount", 1), num(m, "price", 0)));
        }
        List<Quest> quests = new ArrayList<>();
        for (Map<?, ?> m : s.getMapList("quests")) {
            Map<?, ?> r = m.get("reward") instanceof Map<?, ?> rm ? rm : Map.of();
            List<String> items = new ArrayList<>();
            if (r.get("items") instanceof List<?> l) {
                l.forEach(o -> items.add(String.valueOf(o)));
            }
            quests.add(new Quest(str(m, "id"), str(m, "type"), str(m, "target"), num(m, "amount", 1),
                    Boolean.TRUE.equals(m.get("take")), str(m, "text"), str(m, "done"), num(r, "coins", 0),
                    num(r, "friendship", 0), items, r.get("achievement") == null ? null : String.valueOf(r.get("achievement"))));
        }
        Map<String, Node> dialogue = new LinkedHashMap<>();
        ConfigurationSection d = s.getConfigurationSection("dialogue");
        if (d != null) {
            for (String key : d.getKeys(false)) {
                List<Option> options = new ArrayList<>();
                for (Map<?, ?> m : d.getMapList(key + ".options")) {
                    options.add(new Option(str(m, "text"), str(m, "goto"), str(m, "action"), num(m, "min", 0)));
                }
                dialogue.put(key, new Node(d.getString(key + ".text", ""), options));
            }
        }
        return new Character(id, s.getString("name", id), s.getString("title", ""), s.getString("color", "&f"),
                s.getStringList("outfits"), s.getInt("home", 0), s.getBoolean("recruitable"), s.getStringList("likes"),
                s.getStringList("loves"), shop, quests, dialogue);
    }

    private static String str(Map<?, ?> m, String k) {
        Object o = m.get(k);
        return o == null ? null : String.valueOf(o);
    }

    private static int num(Map<?, ?> m, String k, int def) {
        return m.get(k) instanceof Number n ? n.intValue() : def;
    }

    /** "sp:<id>" is a SurvivalPlus item; anything else is a vanilla material. Returns null if unknown. */
    static ItemStack item(String spec, int amount) {
        if (spec.startsWith("sp:")) {
            return Items.exists(spec.substring(3)) ? Items.make(spec.substring(3), amount) : null;
        }
        Material m = Material.matchMaterial(spec);
        return m == null || !m.isItem() ? null : new ItemStack(m, amount);
    }

    /** True if the stack matches an item spec. */
    static boolean matches(ItemStack stack, String spec) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        String id = Items.id(stack);
        if (spec.startsWith("sp:")) {
            return spec.substring(3).equals(id);
        }
        return id == null && stack.getType() == Material.matchMaterial(spec);
    }
}
