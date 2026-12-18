package local.server.survivalplus.life;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.quests.Quests;
import local.server.survivalplus.skills.Skills;
import local.server.survivalplus.skills.Skills.Perk;
import local.server.survivalplus.skills.Skills.Skill;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Right-click harvest with auto-replant, rare crop drops, and cooked meals with buffs. */
public final class Farming implements Listener {
    private static final Map<Material, Material> SEED = Map.of(
            Material.WHEAT, Material.WHEAT_SEEDS, Material.CARROTS, Material.CARROT, Material.POTATOES, Material.POTATO,
            Material.BEETROOTS, Material.BEETROOT_SEEDS, Material.NETHER_WART, Material.NETHER_WART);

    /** meal id -> effects (duration in seconds). */
    private static final Map<String, List<PotionEffect>> MEALS = Map.of(
            "hearty_stew", List.of(new PotionEffect(PotionEffectType.REGENERATION, 20 * 20, 0), new PotionEffect(PotionEffectType.RESISTANCE, 60 * 20, 0)),
            "glazed_porkchop", List.of(new PotionEffect(PotionEffectType.SPEED, 60 * 20, 0), new PotionEffect(PotionEffectType.SATURATION, 5, 0)),
            "golden_pie", List.of(new PotionEffect(PotionEffectType.ABSORPTION, 60 * 20, 1), new PotionEffect(PotionEffectType.REGENERATION, 10 * 20, 1)),
            "fishermans_platter", List.of(new PotionEffect(PotionEffectType.WATER_BREATHING, 180 * 20, 0), new PotionEffect(PotionEffectType.HASTE, 120 * 20, 0)),
            "miners_ration", List.of(new PotionEffect(PotionEffectType.HASTE, 120 * 20, 1), new PotionEffect(PotionEffectType.NIGHT_VISION, 120 * 20, 0)),
            "starfruit", List.of(new PotionEffect(PotionEffectType.JUMP_BOOST, 60 * 20, 1), new PotionEffect(PotionEffectType.SPEED, 60 * 20, 1)));

    public Farming(SurvivalPlus plugin) {
        Items.register("hearty_stew", Material.MUSHROOM_STEW, "&6Hearty Stew", 12, false, "&7Regeneration + Resistance");
        Items.register("glazed_porkchop", Material.COOKED_PORKCHOP, "&6Glazed Porkchop", 10, false, "&7Speed + Saturation");
        Items.register("golden_pie", Material.PUMPKIN_PIE, "&6Golden Pie", 25, true, "&7Absorption II + Regeneration II");
        Items.register("fishermans_platter", Material.COOKED_COD, "&6Fisherman's Platter", 15, false, "&7Water Breathing + Haste");
        Items.register("miners_ration", Material.BREAD, "&6Miner's Ration", 12, false, "&7Haste II + Night Vision");
        Items.register("starfruit", Material.GOLDEN_APPLE, "&eStarfruit", 25, true, "&7A rare harvest. Jump + Speed II", "&8Found while harvesting crops.");
    }

    @EventHandler(ignoreCancelled = true)
    public void onHarvest(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || b == null
                || !SEED.containsKey(b.getType()) || !(b.getBlockData() instanceof Ageable crop)
                || crop.getAge() < crop.getMaximumAge() || e.getPlayer().isSneaking()) {
            return;
        }
        Player p = e.getPlayer();
        e.setCancelled(true);
        Collection<ItemStack> drops = b.getDrops(p.getInventory().getItemInMainHand(), p);
        Material seed = SEED.get(b.getType());
        boolean replanted = false;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int extra = Skills.rank(p, Perk.GREEN_THUMB) * 15;
        for (ItemStack d : drops) {
            if (!replanted && d.getType() == seed) {
                d.setAmount(d.getAmount() - 1);
                replanted = true;
            }
            if (d.getAmount() > 0) {
                b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), d);
                if (r.nextInt(100) < extra) {
                    b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), d.clone());
                }
            }
        }
        crop.setAge(0);
        b.setBlockData(crop);
        if (r.nextInt(400) == 0) {
            b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), Items.make("starfruit"));
        }
        b.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, b.getLocation().add(0.5, 0.5, 0.5), 4, 0.3, 0.3, 0.3);
        p.playSound(b.getLocation(), Sound.BLOCK_CROP_BREAK, 1f, 1f);
        Skills.addXp(p, Skill.FARMING, 3);
        Quests.progress(p, "harvest", 1);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) {
        List<PotionEffect> effects = MEALS.get(Items.id(e.getItem()));
        if (effects == null) {
            return;
        }
        int mult = Skills.rank(e.getPlayer(), Perk.GOURMET) > 0 ? 2 : 1;
        for (PotionEffect fx : effects) {
            e.getPlayer().addPotionEffect(fx.withDuration(fx.getDuration() * mult));
        }
    }
}
