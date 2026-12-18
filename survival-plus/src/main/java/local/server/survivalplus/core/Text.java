package local.server.survivalplus.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;

/** '&'-code text helpers: legacy colours are what the 1.8 client renders anyway. */
public final class Text {
    private static final LegacyComponentSerializer AMP = LegacyComponentSerializer.legacyAmpersand();

    private Text() {
    }

    public static Component c(String s) {
        return AMP.deserialize(s).decoration(TextDecoration.ITALIC, false);
    }

    public static List<Component> lines(List<String> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            out.add(c(line));
        }
        return out;
    }

    public static void send(CommandSender to, String s) {
        to.sendMessage(c(s));
    }

    public static String plain(Component c) {
        return AMP.serialize(c).replaceAll("&[0-9a-fk-or]", "");
    }

    public static String pretty(String enumName) {
        StringBuilder b = new StringBuilder();
        for (String w : enumName.toLowerCase().split("_")) {
            if (!w.isEmpty()) {
                b.append(b.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        return b.toString();
    }

    public static String roman(int n) {
        return switch (n) {
            case 1 -> "I"; case 2 -> "II"; case 3 -> "III"; case 4 -> "IV"; case 5 -> "V";
            default -> String.valueOf(n);
        };
    }
}
