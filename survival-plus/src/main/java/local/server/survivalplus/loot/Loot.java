package local.server.survivalplus.loot;

import local.server.survivalplus.core.Items;
import local.server.survivalplus.gear.Enchants;
import org.bukkit.entity.Enemy;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Adds custom items to every structure chest (vanilla and datapack) and to hostile mob drops. */
public final class Loot implements Listener {
    @EventHandler(ignoreCancelled = true)
    public void onChest(LootGenerateEvent e) {
        if (e.getEntity() != null && !(e.getInventoryHolder() instanceof org.bukkit.block.Container)) {
            return; // mob loot tables are handled below
        }
        List<ItemStack> loot = e.getLoot();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (r.nextInt(100) < 25) {
            loot.add(Items.make("coin_pouch"));
        }
        if (r.nextInt(100) < 15) {
            loot.add(Enchants.randomRune());
        }
        if (r.nextInt(100) < 5) {
            loot.add(Items.make("treasure_crate"));
        }
        if (r.nextInt(100) < 3) {
            loot.add(Items.make("backpack"));
        }
        if (r.nextInt(100) < 2) {
            String[] pets = {"pet_charm_bunny", "pet_charm_kitten", "pet_charm_pup", "pet_charm_chick"};
            loot.add(Items.make(pets[r.nextInt(pets.length)]));
        }
    }

    @EventHandler
    public void onMob(EntityDeathEvent e) {
        if (e.getEntity().getKiller() == null || !(e.getEntity() instanceof Enemy)) {
            return;
        }
        boolean elite = e.getEntity().getPersistentDataContainer().has(Items.key("elite"));
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (r.nextInt(1000) < (elite ? 100 : 5)) {
            e.getDrops().add(Enchants.randomRune());
        }
        if (elite && r.nextInt(100) < 30) {
            e.getDrops().add(Items.make("coin_pouch"));
        }
    }
}
