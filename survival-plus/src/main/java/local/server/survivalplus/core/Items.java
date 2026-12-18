package local.server.survivalplus.core;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Custom items are vanilla materials tagged with sp:id in their PDC: the 1.8 browser client
 * cannot render new item models, so identity lives server-side and the look comes from name/lore.
 */
public final class Items {
    public static NamespacedKey ID;
    public static NamespacedKey UID;
    public static NamespacedKey VALUE;
    private static final Map<String, ItemStack> REGISTRY = new LinkedHashMap<>();

    private Items() {
    }

    public static void init(JavaPlugin plugin) {
        ID = new NamespacedKey(plugin, "id");
        UID = new NamespacedKey(plugin, "uid");
        VALUE = new NamespacedKey(plugin, "value");
    }

    public static NamespacedKey key(String name) {
        return new NamespacedKey("survivalplus", name);
    }

    /** Registers a custom item; value is its sell price in coins (0 = unsellable). */
    public static ItemStack register(String id, Material mat, String name, int value, boolean glint,
                                     List<String> lore, Consumer<ItemMeta> extra) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Text.c(name));
        meta.lore(Text.lines(lore));
        meta.getPersistentDataContainer().set(ID, PersistentDataType.STRING, id);
        if (value > 0) {
            meta.getPersistentDataContainer().set(VALUE, PersistentDataType.INTEGER, value);
        }
        if (glint) {
            // A hidden harmless enchant gives the glint on every client version, including 1.8.
            meta.addEnchant(mat == Material.FISHING_ROD ? Enchantment.UNBREAKING : Enchantment.LURE, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        if (extra != null) {
            extra.accept(meta);
        }
        stack.setItemMeta(meta);
        REGISTRY.put(id, stack);
        return stack;
    }

    public static ItemStack register(String id, Material mat, String name, int value, boolean glint, String... lore) {
        return register(id, mat, name, value, glint, List.of(lore), null);
    }

    public static ItemStack make(String id) {
        return make(id, 1);
    }

    public static ItemStack make(String id, int amount) {
        ItemStack base = REGISTRY.get(id);
        if (base == null) {
            throw new IllegalArgumentException("Unknown custom item " + id);
        }
        ItemStack s = base.clone();
        s.setAmount(amount);
        return s;
    }

    /** A copy with a fresh unique id, for items whose state lives server-side (backpacks). */
    public static ItemStack makeUnique(String id) {
        ItemStack s = make(id);
        s.editMeta(m -> m.getPersistentDataContainer().set(UID, PersistentDataType.STRING, UUID.randomUUID().toString()));
        return s;
    }

    public static boolean exists(String id) {
        return REGISTRY.containsKey(id);
    }

    public static Iterable<String> ids() {
        return REGISTRY.keySet();
    }

    public static String id(ItemStack s) {
        if (s == null || !s.hasItemMeta()) {
            return null;
        }
        return s.getItemMeta().getPersistentDataContainer().get(ID, PersistentDataType.STRING);
    }

    public static boolean is(ItemStack s, String id) {
        return id.equals(id(s));
    }

    public static String uid(ItemStack s) {
        if (s == null || !s.hasItemMeta()) {
            return null;
        }
        return s.getItemMeta().getPersistentDataContainer().get(UID, PersistentDataType.STRING);
    }

    public static int value(ItemStack s) {
        if (s == null || !s.hasItemMeta()) {
            return 0;
        }
        PersistentDataContainer pdc = s.getItemMeta().getPersistentDataContainer();
        return pdc.getOrDefault(VALUE, PersistentDataType.INTEGER, 0);
    }

    public static String encode(ItemStack s) {
        return Base64.getEncoder().encodeToString(s.serializeAsBytes());
    }

    public static ItemStack decode(String s) {
        return ItemStack.deserializeBytes(Base64.getDecoder().decode(s));
    }

    public static ItemStack icon(Material mat, String name, String... lore) {
        ItemStack s = new ItemStack(mat);
        ItemMeta m = s.getItemMeta();
        m.displayName(Text.c(name));
        m.lore(Text.lines(List.of(lore)));
        m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        s.setItemMeta(m);
        return s;
    }
}
