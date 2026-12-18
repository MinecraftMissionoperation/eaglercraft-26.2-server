package local.server.survivalplus.anim;

/** Reaches Rig's package-private sampling for tests. */
public final class RigTestAccess {
    private RigTestAccess() {
    }

    public static double sampleY(double time, boolean loop) {
        Rig.Animation a = new Rig.Animation("t", loop ? 2 : 1, loop)
                .key("b", 0, 0, 0, 0, 0, 0, 0).key("b", 1, 0, 2, 0, 0, 0, 0);
        if (loop) {
            a.key("b", 2, 0, 0, 0, 0, 0, 0);
        }
        return a.sample("b", time).move().getY();
    }
}
