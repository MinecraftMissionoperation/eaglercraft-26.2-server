package local.server.unsafeenchants;

import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;

public final class UnsafeEnchantsPlugin extends JavaPlugin {
    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command can only be used by a player.");
            return true;
        }
        if (args.length != 2) {
            return false;
        }

        String enchantmentName = args[0].toLowerCase(Locale.ROOT);
        NamespacedKey key = enchantmentName.contains(":")
                ? NamespacedKey.fromString(enchantmentName)
                : NamespacedKey.minecraft(enchantmentName);
        Enchantment enchantment = key == null ? null : Enchantment.getByKey(key);
        if (enchantment == null) {
            player.sendMessage("Unknown enchantment: " + args[0]);
            return true;
        }

        final int level;
        try {
            level = Integer.parseInt(args[1]);
        } catch (NumberFormatException exception) {
            player.sendMessage("Level must be an integer from 1 to 2147483647.");
            return true;
        }
        if (level < 1) {
            player.sendMessage("Level must be an integer from 1 to 2147483647.");
            return true;
        }

        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.getType().isAir()) {
            player.sendMessage("Hold the item you want to enchant in your main hand.");
            return true;
        }

        item.addUnsafeEnchantment(enchantment, level);
        player.getInventory().setItemInMainHand(item);
        player.sendMessage("Applied " + key + " level " + level + ".");
        return true;
    }
}
