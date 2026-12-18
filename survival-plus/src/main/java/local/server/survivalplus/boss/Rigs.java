package local.server.survivalplus.boss;

import local.server.survivalplus.anim.Rig;
import local.server.survivalplus.anim.Rig.Animation;
import org.bukkit.Material;
import org.bukkit.entity.Mob;
import org.bukkit.inventory.ItemStack;

/** Armor-stand rigs for the bosses. Every rig has idle, walk, attack and sleep animations. */
final class Rigs {
    private Rigs() {
    }

    private static ItemStack i(Material m) {
        return new ItemStack(m);
    }

    /** Grove Warden: two jointed branches on the shoulders and a leafy crown. */
    static Rig treant(Mob m) {
        Rig r = new Rig(m)
                .bone("crown", null, 0, 3.0, 0, i(Material.OAK_LEAVES), false)
                .bone("armL", null, 0.95, 2.4, 0, i(Material.OAK_LOG), true)
                .bone("leafL", "armL", 0.35, 0.55, 0, i(Material.OAK_LEAVES), true)
                .bone("armR", null, -0.95, 2.4, 0, i(Material.OAK_LOG), true)
                .bone("leafR", "armR", -0.35, 0.55, 0, i(Material.OAK_LEAVES), true);
        r.animation(new Animation("idle", 3, true)
                .key("armL", 0, 0, 0, 0, 0, 0, -8).key("armL", 1.5, 0, 0, 0, 0, 0, 8).key("armL", 3, 0, 0, 0, 0, 0, -8)
                .key("armR", 0, 0, 0, 0, 0, 0, 8).key("armR", 1.5, 0, 0, 0, 0, 0, -8).key("armR", 3, 0, 0, 0, 0, 0, 8)
                .key("crown", 0, 0, 0, 0, 0, 0, 0).key("crown", 1.5, 0, 0.06, 0, 0, 20, 0).key("crown", 3, 0, 0, 0, 0, 0, 0));
        r.animation(new Animation("walk", 1, true)
                .key("armL", 0, 0, 0, 0, -20, 0, -12).key("armL", 0.5, 0, 0, 0, 20, 0, 12).key("armL", 1, 0, 0, 0, -20, 0, -12)
                .key("armR", 0, 0, 0, 0, 20, 0, 12).key("armR", 0.5, 0, 0, 0, -20, 0, -12).key("armR", 1, 0, 0, 0, 20, 0, 12)
                .key("crown", 0, 0, 0, 0, 0, 0, 0).key("crown", 0.5, 0, 0.1, 0, 0, 0, 0).key("crown", 1, 0, 0, 0, 0, 0, 0));
        r.animation(new Animation("attack", 1.2, false)
                .key("armL", 0, 0, 0, 0, 0, 0, 0).key("armL", 0.6, 0, 0.5, 0, -70, 0, -20).key("armL", 0.9, 0, -0.3, 0.4, 45, 0, 0).key("armL", 1.2, 0, 0, 0, 0, 0, 0)
                .key("armR", 0, 0, 0, 0, 0, 0, 0).key("armR", 0.6, 0, 0.5, 0, -70, 0, 20).key("armR", 0.9, 0, -0.3, 0.4, 45, 0, 0).key("armR", 1.2, 0, 0, 0, 0, 0, 0)
                .key("crown", 0, 0, 0, 0, 0, 0, 0).key("crown", 0.9, 0, -0.3, 0.2, 25, 0, 0).key("crown", 1.2, 0, 0, 0, 0, 0, 0));
        r.animation(new Animation("sleep", 4, true)
                .key("armL", 0, 0, -0.3, 0, 35, 0, 25).key("armL", 2, 0, -0.35, 0, 38, 0, 25).key("armL", 4, 0, -0.3, 0, 35, 0, 25)
                .key("armR", 0, 0, -0.3, 0, 35, 0, -25).key("armR", 2, 0, -0.35, 0, 38, 0, -25).key("armR", 4, 0, -0.3, 0, 35, 0, -25)
                .key("crown", 0, 0, -0.2, 0.2, 30, 0, 0).key("crown", 4, 0, -0.2, 0.2, 30, 0, 0));
        r.play("sleep");
        return r;
    }

    /** Tempest Seraph: two-segment wings that flap, plus a halo. */
    static Rig seraph(Mob m) {
        Rig r = new Rig(m)
                .bone("halo", null, 0, 2.25, 0, i(Material.GOLD_BLOCK), true)
                .bone("wingL", null, 0.45, 1.5, -0.35, i(Material.WHITE_WOOL), true)
                .bone("tipL", "wingL", 0.6, 0.25, -0.1, i(Material.WHITE_WOOL), true)
                .bone("wingR", null, -0.45, 1.5, -0.35, i(Material.WHITE_WOOL), true)
                .bone("tipR", "wingR", -0.6, 0.25, -0.1, i(Material.WHITE_WOOL), true);
        r.animation(flap("idle", 1.6, 25));
        r.animation(flap("walk", 0.8, 35));
        r.animation(flap("attack", 0.6, 60).key("halo", 0, 0, 0, 0, 0, 0, 0).key("halo", 0.3, 0, 0.4, 0, 0, 180, 0).key("halo", 0.6, 0, 0, 0, 0, 360, 0));
        r.animation(new Animation("sleep", 3, true)
                .key("wingL", 0, 0, 0, 0, 0, 0, -50).key("wingL", 3, 0, 0, 0, 0, 0, -50)
                .key("wingR", 0, 0, 0, 0, 0, 0, 50).key("wingR", 3, 0, 0, 0, 0, 0, 50)
                .key("halo", 0, 0, -0.1, 0, 0, 0, 0).key("halo", 1.5, 0, 0, 0, 0, 0, 0).key("halo", 3, 0, -0.1, 0, 0, 0, 0));
        r.play("sleep");
        return r;
    }

    private static Animation flap(String name, double length, double degrees) {
        double h = length / 2;
        return new Animation(name, length, true)
                .key("wingL", 0, 0, 0, 0, 0, 0, degrees).key("wingL", h, 0, 0, 0, 0, 0, -degrees).key("wingL", length, 0, 0, 0, 0, 0, degrees)
                .key("tipL", 0, 0, 0, 0, 0, 0, degrees / 2).key("tipL", h, 0, 0, 0, 0, 0, -degrees / 2).key("tipL", length, 0, 0, 0, 0, 0, degrees / 2)
                .key("wingR", 0, 0, 0, 0, 0, 0, -degrees).key("wingR", h, 0, 0, 0, 0, 0, degrees).key("wingR", length, 0, 0, 0, 0, 0, -degrees)
                .key("tipR", 0, 0, 0, 0, 0, 0, -degrees / 2).key("tipR", h, 0, 0, 0, 0, 0, degrees / 2).key("tipR", length, 0, 0, 0, 0, 0, -degrees / 2);
    }

    static Rig iceCrown(Mob m) {
        return orbit(m, 2.5, 1.3, Material.PACKED_ICE, Material.ICE, 4);
    }

    static Rig lavaCrown(Mob m) {
        return orbit(m, 3.8, 2.2, Material.NETHERRACK, Material.GLOWSTONE, 6);
    }

    static Rig voidHalo(Mob m) {
        return orbit(m, 3.3, 1.6, Material.OBSIDIAN, Material.PURPLE_STAINED_GLASS, 6);
    }

    /** The Deep King's floating crown with two orbiting orbs. */
    static Rig crown(Mob m) {
        return orbit(m, 2.9, 0.9, Material.GOLD_BLOCK, Material.GOLD_BLOCK, 2);
    }

    /**
     * Shards orbit a hub bone: the hub spins and its children inherit the rotation through the
     * bone hierarchy. On attack the shards fly outward; asleep they sink and slow down.
     */
    private static Rig orbit(Mob m, double height, double radius, Material a, Material b, int count) {
        Rig r = new Rig(m).bone("hub", null, 0, height, 0, null, true);
        Animation idle = new Animation("idle", 4, true).key("hub", 0, 0, 0, 0, 0, 0, 0).key("hub", 4, 0, 0, 0, 0, 360, 0);
        Animation walk = new Animation("walk", 2, true).key("hub", 0, 0, 0, 0, 0, 0, 0).key("hub", 2, 0, 0, 0, 0, 360, 0);
        Animation attack = new Animation("attack", 1, false).key("hub", 0, 0, 0, 0, 0, 0, 0).key("hub", 1, 0, 0.3, 0, 0, 720, 0);
        Animation sleep = new Animation("sleep", 8, true).key("hub", 0, 0, -0.9, 0, 0, 0, 0).key("hub", 8, 0, -0.9, 0, 0, 360, 0);
        for (int k = 0; k < count; k++) {
            double ang = Math.PI * 2 * k / count;
            double x = Math.cos(ang) * radius;
            double z = Math.sin(ang) * radius;
            String name = "shard" + k;
            r.bone(name, "hub", x, 0, z, i(k % 2 == 0 ? a : b), true);
            idle.key(name, 0, 0, 0, 0, 0, 0, 0).key(name, 2, 0, 0.15, 0, 0, 0, 0).key(name, 4, 0, 0, 0, 0, 0, 0);
            attack.key(name, 0, 0, 0, 0, 0, 0, 0).key(name, 0.5, x * 0.8, 0, z * 0.8, 45, 0, 45).key(name, 1, 0, 0, 0, 0, 0, 0);
        }
        r.animation(idle).animation(walk).animation(attack).animation(sleep);
        r.play("sleep");
        return r;
    }
}
