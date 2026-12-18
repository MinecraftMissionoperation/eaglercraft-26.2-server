package local.server.survivalplus.life;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Text;
import local.server.survivalplus.econ.Economy;
import local.server.survivalplus.gear.Enchants;
import local.server.survivalplus.quests.Quests;
import local.server.survivalplus.skills.Skills;
import local.server.survivalplus.skills.Skills.Perk;
import local.server.survivalplus.skills.Skills.Skill;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Rare fish, realm fish and treasure crates on top of vanilla fishing. */
public final class Fishing implements Listener {
    private static final List<String> RARE = List.of("golden_koi", "moonscale_bass", "ember_eel", "frostfin_trout", "void_angler");

    public Fishing(SurvivalPlus plugin) {
        Items.register("golden_koi", Material.TROPICAL_FISH, "&6Golden Koi", 45, true, "&7A shimmering rare catch.", "&eSells for 45 coins.");
        Items.register("moonscale_bass", Material.COD, "&9Moonscale Bass", 35, true, "&7Bites only under moonlight.", "&eSells for 35 coins.");
        Items.register("ember_eel", Material.SALMON, "&cEmber Eel", 60, true, "&7Warm to the touch.", "&eSells for 60 coins.");
        Items.register("frostfin_trout", Material.COD, "&bFrostfin Trout", 50, true, "&7Frozen solid, yet alive.", "&eSells for 50 coins.");
        Items.register("void_angler", Material.PUFFERFISH, "&5Void Angler", 90, true, "&7It stares back.", "&eSells for 90 coins.");
        Items.register("treasure_crate", Material.CHEST, "&eTreasure Crate", 0, true, "&7Right-click to open.");
        Items.register("coin_pouch", Material.RABBIT_HIDE, "&6Coin Pouch", 0, true, "&7Right-click for 20-80 coins.");
    }

    @EventHandler(ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(e.getCaught() instanceof Item caught)) {
            return;
        }
        Player p = e.getPlayer();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int treasure = Skills.rank(p, Perk.TREASURE_HUNTER) > 0 ? 8 : 3;
        int rare = 6 + 4 * Skills.rank(p, Perk.ANGLER);
        if (r.nextInt(100) < treasure) {
            caught.setItemStack(Items.make("treasure_crate"));
        } else if (r.nextInt(100) < rare) {
            caught.setItemStack(Items.make(rareFor(p)));
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 2f);
            Text.send(p, "&6Rare catch!");
        }
        if (Skills.rank(p, Perk.DOUBLE_CATCH) > 0 && r.nextInt(100) < 20) {
            p.getWorld().dropItem(p.getLocation(), caught.getItemStack().clone());
        }
        Skills.addXp(p, Skill.FISHING, 10);
        Quests.progress(p, "fish", 1);
        if (Data.add(p, "stats.fish", 1) >= 100) {
            Quests.unlock(p, "MASTER_ANGLER");
        }
    }

    private static String rareFor(Player p) {
        String world = p.getWorld().getName();
        if (world.contains("volcanic")) {
            return "ember_eel";
        }
        if (world.contains("frozen")) {
            return "frostfin_trout";
        }
        if (world.contains("corrupted")) {
            return "void_angler";
        }
        long time = p.getWorld().getTime();
        return time > 13000 && time < 23000 ? "moonscale_bass" : RARE.get(ThreadLocalRandom.current().nextInt(2));
    }

    @EventHandler
    public void onOpen(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        ItemStack hand = e.getItem();
        String id = Items.id(hand);
        if (!"treasure_crate".equals(id) && !"coin_pouch".equals(id)) {
            return;
        }
        e.setCancelled(true);
        Player p = e.getPlayer();
        hand.setAmount(hand.getAmount() - 1);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (id.equals("coin_pouch")) {
            int coins = r.nextInt(20, 81);
            Economy.give(p, coins);
            Text.send(p, "&6+" + coins + " coins");
        } else {
            give(p, new ItemStack(Material.DIAMOND, r.nextInt(1, 3)));
            give(p, Enchants.randomRune());
            int coins = r.nextInt(50, 151);
            Economy.give(p, coins);
            if (r.nextInt(100) < 20) {
                give(p, Items.make(r.nextBoolean() ? "backpack" : "pet_charm_bunny"));
            }
            Text.send(p, "&eThe crate held treasure and &6" + coins + " coins&e!");
        }
        p.playSound(p.getLocation(), Sound.BLOCK_CHEST_OPEN, 1f, 1.2f);
    }

    private static void give(Player p, ItemStack s) {
        p.getInventory().addItem(s).values().forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
    }
}
