package local.server.survivalplus.craft;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Items;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;

import java.util.ArrayList;
import java.util.List;

/** All custom crafting recipes. Custom ingredients match by exact item, so look-alikes don't work. */
public final class Recipes implements Listener {
    private final List<NamespacedKey> keys = new ArrayList<>();
    private final SurvivalPlus plugin;

    public Recipes(SurvivalPlus plugin) {
        this.plugin = plugin;
        shaped("waystone", "waystone", 1, new String[]{"PEP", "SDS", "OOO"},
                'P', Material.ENDER_PEARL, 'E', Material.EMERALD, 'S', Material.STONE_BRICKS, 'D', Material.DIAMOND, 'O', Material.OBSIDIAN);
        shaped("backpack", "backpack", 1, new String[]{"LSL", "LCL", "LLL"}, 'L', Material.LEATHER, 'S', Material.STRING, 'C', Material.CHEST);
        shaped("large_backpack", "large_backpack", 1, new String[]{"LDL", "CLC", "LLL"},
                'L', Material.LEATHER, 'D', Material.DIAMOND, 'C', Material.CHEST);
        shaped("arcane_wand", "arcane_wand", 1, new String[]{" LP", " BL", "B  "}, 'L', Material.LAPIS_BLOCK, 'P', Material.ENDER_PEARL, 'B', Material.BLAZE_ROD);
        shapeless("mount_whistle", "mount_whistle", Material.SADDLE, Material.GOLDEN_CARROT, Material.GOLD_INGOT, Material.GOLD_INGOT);
        shapeless("pet_bunny", "pet_charm_bunny", Material.RABBIT_FOOT, Material.GOLD_BLOCK, Material.CARROT);
        shapeless("pet_kitten", "pet_charm_kitten", Material.COD, Material.GOLD_BLOCK, Material.STRING);
        shapeless("pet_pup", "pet_charm_pup", Material.BONE, Material.GOLD_BLOCK, Material.BEEF);
        shapeless("pet_chick", "pet_charm_chick", Material.EGG, Material.GOLD_BLOCK, Material.WHEAT_SEEDS);
        shapeless("hearty_stew", "hearty_stew", Material.BOWL, Material.COOKED_BEEF, Material.CARROT, Material.POTATO, Material.BROWN_MUSHROOM);
        shapeless("glazed_porkchop", "glazed_porkchop", Material.COOKED_PORKCHOP, Material.SUGAR, Material.APPLE);
        shapeless("golden_pie", "golden_pie", Material.PUMPKIN_PIE, Material.GOLDEN_CARROT);
        shapeless("fishermans_platter", "fishermans_platter", Material.COOKED_COD, Material.COOKED_SALMON, Material.BREAD);
        shapeless("miners_ration", "miners_ration", Material.BREAD, Material.COOKED_BEEF, Material.COAL);

        // Realm keys: each needs essence from the previous realm's boss.
        shapelessMixed("key_enchanted_forest", "key_enchanted_forest", Material.TRIPWIRE_HOOK, Material.EMERALD, Material.OAK_SAPLING, Material.DIAMOND);
        keyRecipe("frozen_wilds", "essence_enchanted_forest", Material.PACKED_ICE);
        keyRecipe("desert_ruins", "essence_frozen_wilds", Material.GOLD_BLOCK);
        keyRecipe("skylands", "essence_desert_ruins", Material.FEATHER);
        keyRecipe("volcanic_wastes", "essence_skylands", Material.BLAZE_ROD);
        keyRecipe("underground_kingdom", "essence_volcanic_wastes", Material.GOLDEN_PICKAXE);
        keyRecipe("corrupted_realm", "essence_underground_kingdom", Material.ENDER_EYE);

        // Boss sigils and the raid horn.
        sigil("sigil_grove_warden", "essence_shard", Material.OAK_LOG, Material.OAK_LEAVES);
        sigil("sigil_frost_monarch", "essence_shard", Material.PACKED_ICE, Material.SNOW_BLOCK);
        sigil("sigil_sand_pharaoh", "essence_shard", Material.CHISELED_SANDSTONE, Material.GOLD_INGOT);
        sigil("sigil_tempest_seraph", "essence_shard", Material.FEATHER, Material.GHAST_TEAR);
        sigil("sigil_inferno_titan", "essence_shard", Material.MAGMA_CREAM, Material.BLAZE_POWDER);
        sigil("sigil_deep_king", "essence_shard", Material.GOLD_BLOCK, Material.IRON_BLOCK);
        sigil("sigil_void_sovereign", "essence_shard", Material.ENDER_EYE, Material.OBSIDIAN);
        shaped("war_horn", "war_horn", 1, new String[]{"IGI", "GBG", "IGI"}, 'I', Material.IRON_BLOCK, 'G', Material.GOLD_INGOT, 'B', Material.BONE_BLOCK);

        // Legendary forging: 3 essence + base item.
        forge("verdant_edge", "essence_enchanted_forest", Material.DIAMOND_SWORD);
        forge("frostfang", "essence_frozen_wilds", Material.DIAMOND_AXE);
        forge("sunscar_bow", "essence_desert_ruins", Material.BOW);
        forge("galewalker_boots", "essence_skylands", Material.DIAMOND_BOOTS);
        forge("magmaheart_plate", "essence_volcanic_wastes", Material.DIAMOND_CHESTPLATE);
        forge("kingsguard_helm", "essence_underground_kingdom", Material.GOLDEN_HELMET);
        forge("void_reaver", "essence_corrupted_realm", Material.NETHERITE_SWORD);
    }

    private ItemStack result(String id, int amount) {
        return Items.make(id, amount);
    }

    private NamespacedKey key(String name) {
        NamespacedKey k = new NamespacedKey(plugin, name);
        Bukkit.removeRecipe(k);
        keys.add(k);
        return k;
    }

    private void shaped(String name, String id, int amount, String[] shape, Object... ingredients) {
        ShapedRecipe r = new ShapedRecipe(key(name), result(id, amount));
        r.shape(shape);
        for (int i = 0; i < ingredients.length; i += 2) {
            Object v = ingredients[i + 1];
            r.setIngredient((Character) ingredients[i], v instanceof Material m ? new RecipeChoice.MaterialChoice(m)
                    : new RecipeChoice.ExactChoice(Items.make((String) v)));
        }
        Bukkit.addRecipe(r);
    }

    private void shapeless(String name, String id, Material... ingredients) {
        ShapelessRecipe r = new ShapelessRecipe(key(name), result(id, 1));
        for (Material m : ingredients) {
            r.addIngredient(m);
        }
        Bukkit.addRecipe(r);
    }

    private void shapelessMixed(String name, String id, Object... ingredients) {
        ShapelessRecipe r = new ShapelessRecipe(key(name), result(id, 1));
        for (Object v : ingredients) {
            r.addIngredient(v instanceof Material m ? new RecipeChoice.MaterialChoice(m) : new RecipeChoice.ExactChoice(Items.make((String) v)));
        }
        Bukkit.addRecipe(r);
    }

    private void keyRecipe(String realm, String essence, Material flavor) {
        shapelessMixed("key_" + realm, "key_" + realm, Material.TRIPWIRE_HOOK, essence, essence, flavor, Material.DIAMOND);
    }

    private void sigil(String id, String shard, Material a, Material b) {
        shaped(id, id, 1, new String[]{"ABA", "BSB", "ABA"}, 'A', a, 'B', b, 'S', shard);
    }

    private void forge(String legendary, String essence, Material base) {
        shaped("forge_" + legendary, legendary, 1, new String[]{" E ", "EBE", " N "}, 'E', essence, 'B', base, 'N', Material.DIAMOND_BLOCK);
    }

    /** Paper matches ExactChoice strictly, but vanilla repair/combining could still leak custom items into vanilla recipes. */
    @EventHandler
    public void onPrepare(PrepareItemCraftEvent e) {
        CraftingInventory inv = e.getInventory();
        Recipe r = e.getRecipe();
        boolean ours = r instanceof org.bukkit.Keyed k && k.getKey().getNamespace().equals(plugin.getName().toLowerCase());
        if (ours || r == null) {
            return;
        }
        for (ItemStack s : inv.getMatrix()) {
            if (Items.id(s) != null) {
                inv.setResult(null); // custom items are never plain ingredients
                return;
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        p.discoverRecipes(keys);
    }
}
