package local.server.survivalplus.core;

import local.server.survivalplus.SurvivalPlus;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Chest GUIs. Read-only unless editable; editable menus can veto items with a filter. */
public final class Menu implements InventoryHolder {
    private final Inventory inventory;
    private final Map<Integer, Consumer<Player>> actions = new HashMap<>();
    private final Set<Integer> locked = new HashSet<>();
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

    /** Keeps a decoration or button in place in an otherwise editable menu. */
    public Menu lock(int slot) {
        locked.add(slot);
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
        private void dispatch(Menu menu, InventoryClickEvent event, Consumer<Player> action) {
            if (!(event.getWhoClicked() instanceof Player p) || action == null) return;
            // Inventory changes are safe after the click event has finished.
            Bukkit.getScheduler().runTask(SurvivalPlus.get(), () -> {
                if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder() == menu) action.accept(p);
            });
        }

        @EventHandler
        public void onClick(InventoryClickEvent e) {
            if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) {
                return;
            }
            boolean top = e.getClickedInventory() == e.getView().getTopInventory();
            if (menu.editable) {
                if (e.getAction() == InventoryAction.COLLECT_TO_CURSOR || e.getClick() == ClickType.SWAP_OFFHAND
                        || (!top && e.isShiftClick() && !menu.locked.isEmpty())) {
                    e.setCancelled(true);
                    return;
                }
                ItemStack moving = top ? e.getCursor() : e.getCurrentItem();
                if (e.getHotbarButton() >= 0 && top) {
                    moving = e.getWhoClicked().getInventory().getItem(e.getHotbarButton());
                }
                if ((top || e.isShiftClick()) && moving != null && !moving.getType().isAir() && !menu.accepts.test(moving)) {
                    e.setCancelled(true);
                }
                if (top && (menu.locked.contains(e.getSlot()) || menu.actions.containsKey(e.getSlot()))) {
                    e.setCancelled(true);
                    Consumer<Player> action = menu.actions.get(e.getSlot());
                    if ((e.isLeftClick() || e.isRightClick()) && !e.isShiftClick()) dispatch(menu, e, action);
                }
                return;
            }
            e.setCancelled(true);
            if (top && (e.isLeftClick() || e.isRightClick()) && !e.isShiftClick())
                dispatch(menu, e, menu.actions.get(e.getSlot()));
        }

        @EventHandler
        public void onDrag(InventoryDragEvent e) {
            if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) {
                return;
            }
            int topSize = e.getView().getTopInventory().getSize();
            boolean touchesTop = e.getRawSlots().stream().anyMatch(s -> s < topSize);
            boolean touchesLocked = e.getRawSlots().stream().anyMatch(menu.locked::contains);
            if (touchesLocked || touchesTop && (!menu.editable || !menu.accepts.test(e.getOldCursor()))) {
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
