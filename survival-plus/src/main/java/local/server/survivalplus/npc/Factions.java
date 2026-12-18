package local.server.survivalplus.npc;

import local.server.survivalplus.SurvivalPlus;
import local.server.survivalplus.core.Data;
import local.server.survivalplus.core.Items;
import local.server.survivalplus.core.Menu;
import local.server.survivalplus.core.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Village standing is derived from completed quests, including those completed before factions existed. */
public final class Factions {
    enum Faction {
        LANTERN_KEEPERS("Lantern Keepers", Material.LANTERN, Set.of("hana", "mika")),
        FORGE_HALL("Forge Hall", Material.ANVIL, Set.of("rin", "akari")),
        TRAIL_WARDENS("Trail Wardens", Material.COMPASS, Set.of("sora")),
        ARCHIVE_CIRCLE("Archive Circle", Material.BOOK, Set.of("yuki")),
        RIVER_WARDENS("River Wardens", Material.COD, Set.of("kaito"));

        final String title;
        final Material icon;
        final Set<String> members;

        Faction(String title, Material icon, Set<String> members) {
            this.title = title;
            this.icon = icon;
            this.members = members;
        }
    }

    private static final String[] RANKS = {"Visitor", "Helper", "Trusted", "Honored"};
    private static final int[] THRESHOLDS = {0, 10, 20, 30};

    public Factions(SurvivalPlus plugin) {
        plugin.command("factions", (sender, args) -> {
            if (sender instanceof Player p) open(p);
        });
    }

    static int points(List<String> completed) {
        return new HashSet<>(completed).stream().filter(id -> id != null && !id.isEmpty())
                .mapToInt(id -> id.startsWith("scene_") ? 20 : 5).sum();
    }

    static int rank(int points) {
        for (int i = THRESHOLDS.length - 1; i >= 0; i--) if (points >= THRESHOLDS[i]) return i;
        return 0;
    }

    private static int standing(Player p, Faction faction) {
        return faction.members.stream().mapToInt(id -> points(Data.of(p).getStringList("npc." + id + ".done"))).sum();
    }

    static void reportQuest(Player p, String character, boolean scene) {
        for (Faction faction : Faction.values()) {
            if (!faction.members.contains(character)) continue;
            int after = standing(p, faction);
            int before = Math.max(0, after - (scene ? 20 : 5));
            Text.send(p, "&e" + faction.title + " &7+" + (scene ? 20 : 5) + " standing.");
            if (rank(after) > rank(before)) Text.send(p, "&aNew standing: &f" + RANKS[rank(after)] + "&a.");
            return;
        }
    }

    private void open(Player p) {
        Menu menu = new Menu(1, "Village factions");
        int slot = 2;
        for (Faction faction : Faction.values()) {
            int score = standing(p, faction);
            int tier = rank(score);
            String next = tier + 1 < RANKS.length ? " &8/ " + THRESHOLDS[tier + 1] : "";
            menu.set(slot++, Items.icon(faction.icon, "&e" + faction.title,
                    "&7" + RANKS[tier] + " &8• &f" + score + next,
                    "&8Complete member requests for standing.",
                    "&7Members: " + String.join(", ", faction.members.stream().sorted().map(Text::pretty).toList())), null);
        }
        menu.open(p);
    }
}
