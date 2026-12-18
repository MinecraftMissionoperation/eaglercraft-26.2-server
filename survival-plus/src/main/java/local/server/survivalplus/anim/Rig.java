package local.server.survivalplus.anim;

import local.server.survivalplus.core.Items;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.EulerAngle;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Skeletal animation for clients without custom models (EaglercraftX 1.8): each bone is an
 * invisible marker armor stand wearing a block or item on its head. Bones form a hierarchy, and
 * keyframed animations are sampled with eased interpolation and cross-faded when switching.
 * Everything is server-driven, so every viewer sees the same pose (multiplayer sync for free).
 */
public final class Rig {
    /** Height of the head item above a marker stand's feet. */
    private static final double HEAD_Y = 1.45;
    private static final double SMALL_HEAD_Y = 0.72;

    public static final class Bone {
        final String name;
        final Bone parent;
        final Vector offset;
        final ItemStack item;
        final boolean small;
        ArmorStand stand;
        Vector worldOffset = new Vector();
        EulerAngle worldRot = EulerAngle.ZERO;

        Bone(String name, Bone parent, Vector offset, ItemStack item, boolean small) {
            this.name = name;
            this.parent = parent;
            this.offset = offset;
            this.item = item;
            this.small = small;
        }
    }

    public record Key(double t, Vector move, EulerAngle rot) {
        static final Key REST = new Key(0, new Vector(), EulerAngle.ZERO);
    }

    public static final class Animation {
        final String name;
        final double length;
        final boolean loop;
        final Map<String, List<Key>> tracks = new HashMap<>();

        public Animation(String name, double length, boolean loop) {
            this.name = name;
            this.length = length;
            this.loop = loop;
        }

        /** Adds a keyframe: time in seconds, translation in blocks, rotation in degrees. */
        public Animation key(String bone, double t, double dx, double dy, double dz, double rx, double ry, double rz) {
            tracks.computeIfAbsent(bone, b -> new ArrayList<>())
                    .add(new Key(t, new Vector(dx, dy, dz), new EulerAngle(Math.toRadians(rx), Math.toRadians(ry), Math.toRadians(rz))));
            return this;
        }

        Key sample(String bone, double time) {
            List<Key> keys = tracks.get(bone);
            if (keys == null || keys.isEmpty()) {
                return Key.REST;
            }
            double t = loop ? time % length : Math.min(time, length);
            Key prev = keys.get(0);
            if (t <= prev.t) {
                return prev;
            }
            for (Key next : keys) {
                if (next.t >= t) {
                    double span = next.t - prev.t;
                    double f = span <= 0 ? 1 : (t - prev.t) / span;
                    return lerp(prev, next, ease(f));
                }
                prev = next;
            }
            return prev;
        }
    }

    static double ease(double f) {
        return f * f * (3 - 2 * f); // smoothstep
    }

    static Key lerp(Key a, Key b, double f) {
        Vector m = a.move.clone().multiply(1 - f).add(b.move.clone().multiply(f));
        EulerAngle r = new EulerAngle(a.rot.getX() + (b.rot.getX() - a.rot.getX()) * f,
                a.rot.getY() + (b.rot.getY() - a.rot.getY()) * f, a.rot.getZ() + (b.rot.getZ() - a.rot.getZ()) * f);
        return new Key(0, m, r);
    }

    private final Entity anchor;
    private final Map<String, Bone> bones = new LinkedHashMap<>();
    private final Map<String, Animation> animations = new HashMap<>();
    private Animation current;
    private Animation previous;
    private double time;
    private double previousTime;
    private final int blendTicks = 6;
    private int blendLeft;
    private Location lastAnchor;

    public Rig(Entity anchor) {
        this.anchor = anchor;
    }

    /** Offsets are in model space: +x left, +y up, +z forward, relative to the parent bone (or the anchor's feet). */
    public Rig bone(String name, String parent, double x, double y, double z, ItemStack item, boolean small) {
        bones.put(name, new Bone(name, parent == null ? null : bones.get(parent), new Vector(x, y, z), item, small));
        return this;
    }

    public Rig animation(Animation a) {
        animations.put(a.name, a);
        if (current == null) {
            current = a;
        }
        return this;
    }

    public void spawn() {
        for (Bone b : bones.values()) {
            b.stand = anchor.getWorld().spawn(anchor.getLocation(), ArmorStand.class, s -> {
                s.setMarker(true);
                s.setInvisible(true);
                s.setGravity(false);
                s.setSmall(b.small);
                s.setPersistent(false);
                s.setInvulnerable(true);
                s.setSilent(true);
                s.getEquipment().setHelmet(b.item);
                s.getPersistentDataContainer().set(Items.key("rig"), PersistentDataType.BYTE, (byte) 1);
            });
        }
    }

    public void play(String name) {
        Animation next = animations.get(name);
        if (next == null || next == current) {
            return;
        }
        previous = current;
        previousTime = time;
        current = next;
        time = 0;
        blendLeft = blendTicks;
    }

    /** True while a non-looping animation (e.g. an attack) is still playing. */
    public boolean busy() {
        return current != null && !current.loop && time < current.length;
    }

    public boolean moving() {
        Location now = anchor.getLocation();
        boolean m = lastAnchor != null && lastAnchor.getWorld() == now.getWorld() && lastAnchor.distanceSquared(now) > 0.0025;
        lastAnchor = now;
        return m;
    }

    public void tick() {
        if (current == null || !anchor.isValid()) {
            return;
        }
        time += 0.05;
        previousTime += 0.05;
        double w = blendLeft > 0 ? 1 - (double) blendLeft / blendTicks : 1;
        if (blendLeft > 0) {
            blendLeft--;
        }
        Location base = anchor.getLocation();
        double yaw = Math.toRadians(base.getYaw());
        for (Bone b : bones.values()) {
            Key k = current.sample(b.name, time);
            if (w < 1 && previous != null) {
                k = lerp(previous.sample(b.name, previousTime), k, w);
            }
            Vector local = b.offset.clone().add(k.move);
            if (b.parent != null) {
                EulerAngle pr = b.parent.worldRot;
                local.rotateAroundX(pr.getX()).rotateAroundY(pr.getY()).rotateAroundZ(pr.getZ());
                b.worldOffset = b.parent.worldOffset.clone().add(local);
                b.worldRot = new EulerAngle(pr.getX() + k.rot.getX(), pr.getY() + k.rot.getY(), pr.getZ() + k.rot.getZ());
            } else {
                b.worldOffset = local;
                b.worldRot = k.rot;
            }
            if (b.stand == null || !b.stand.isValid()) {
                continue;
            }
            Vector world = b.worldOffset.clone().rotateAroundY(-yaw);
            Location at = base.clone().add(world).subtract(0, b.small ? SMALL_HEAD_Y : HEAD_Y, 0);
            at.setYaw(base.getYaw());
            at.setPitch(0);
            b.stand.teleport(at);
            b.stand.setHeadPose(b.worldRot);
        }
        if (!current.loop && time >= current.length && animations.containsKey("idle")) {
            play("idle");
        }
    }

    public void remove() {
        for (Bone b : bones.values()) {
            if (b.stand != null) {
                b.stand.remove();
            }
        }
    }
}
