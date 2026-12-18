package local.server.survivalplus.core;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Chest GUIs. Read-only unless editable; editable menus can veto items with a filter. */
public final class Menu implements InventoryHolder {
    private final Inventory inventory;
    private final Map<Integer, Consumer<Player>> actions = new HashMap<>();
    private boolean editable;
    private Predicate<ItemStack> accepts = s -> true;
    private Consumer<Inventory> onClose;

    public Menu(int rows, String title) {
        // The 1.8 client rejects window titles over 32 characters.
        String t = title.length() > 32 ? title.substring(0, 32) : title;
        this.inventory = Bukkit.createInventory(this, rows * 9, Text.c(t));
    }

    public Menu set(int slot, ItemStack icon, Consumer<Player> action) {
        inventory.setItem(slot, icon);
        if (action != null) {
            actions.put(slot, action);
        }
        return this;
    }

    public Menu editable(Predicate<ItemStack> accepts, Consumer<Inventory> onClose) {
        this.editable = true;
        this.accepts = accepts;
        this.onClose = onClose;
        return this;
    }

    public void open(Player p) {
        p.openInventory(inventory);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public static final class Events implements Listener {
        @EventHandler
        public void onClick(InventoryClickEvent e) {
            if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) {
                return;
            }
            boolean top = e.getClickedInventory() == e.getView().getTopInventory();
            if (menu.editable) {
                ItemStack moving = top ? e.getCursor() : e.getCurrentItem();
                if (e.getHotbarButton() >= 0 && top) {
                    moving = e.getWhoClicked().getInventory().getItem(e.getHotbarButton());
                }
                if ((top || e.isShiftClick()) && moving != null && !moving.getType().isAir() && !menu.accepts.test(moving)) {
                    e.setCancelled(true);
                }
                if (top && menu.actions.containsKey(e.getSlot())) {
                    e.setCancelled(true);
                    menu.actions.get(e.getSlot()).accept((Player) e.getWhoClicked());
                }
                return;
            }
            e.setCancelled(true);
            if (top && e.getWhoClicked() instanceof Player p) {
                Consumer<Player> action = menu.actions.get(e.getSlot());
                if (action != null) {
                    action.accept(p);
                }
            }
        }

        @EventHandler
        public void onDrag(InventoryDragEvent e) {
            if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) {
                return;
            }
            int topSize = e.getView().getTopInventory().getSize();
            boolean touchesTop = e.getRawSlots().stream().anyMatch(s -> s < topSize);
            if (touchesTop && (!menu.editable || !menu.accepts.test(e.getOldCursor()))) {
                e.setCancelled(true);
            }
        }

        @EventHandler
        public void onClose(InventoryCloseEvent e) {
            if (e.getInventory().getHolder() instanceof Menu menu && menu.onClose != null) {
                menu.onClose.accept(e.getInventory());
            }
        }
    }
}
