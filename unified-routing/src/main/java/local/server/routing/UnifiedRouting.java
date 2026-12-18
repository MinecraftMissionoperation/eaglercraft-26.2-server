package local.server.routing;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.command.PlayerAvailableCommandsEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps player traffic on the single gameplay backend. Console administration remains available. */
@Plugin(id = "unifiedrouting", name = "UnifiedRouting", version = "1.0.0")
public final class UnifiedRouting {
    private final ProxyServer proxy;
    private final Set<String> blocked = ConcurrentHashMap.newKeySet();

    @Inject
    public UnifiedRouting(ProxyServer proxy) {
        this.proxy = proxy;
        blocked.addAll(Set.of("server", "servers", "send", "connect", "switchserver"));
    }

    private String label(String value) {
        String result = value.toLowerCase(Locale.ROOT);
        int colon = result.lastIndexOf(':');
        return colon < 0 ? result : result.substring(colon + 1);
    }

    @Subscribe(order = PostOrder.LAST)
    public void initialize(ProxyInitializeEvent event) {
        var commands = proxy.getCommandManager();
        for (String name : new HashSet<>(blocked)) {
            CommandMeta meta = commands.getCommandMeta(name);
            if (meta != null) blocked.addAll(meta.getAliases());
        }
        // Remove the built-in server selector, including its registered aliases.
        CommandMeta selector = commands.getCommandMeta("server");
        if (selector != null) commands.unregister(selector);
    }

    @Subscribe(order = PostOrder.LAST)
    public void onCommand(CommandExecuteEvent event) {
        if (!(event.getCommandSource() instanceof Player)) return;
        String first = event.getCommand().strip().split("\\s+", 2)[0];
        if (blocked.contains(label(first))) {
            event.setResult(CommandExecuteEvent.CommandResult.denied());
        }
    }

    @Subscribe(order = PostOrder.LAST)
    public void onCommands(PlayerAvailableCommandsEvent event) {
        event.getRootNode().getChildren().removeIf(node -> blocked.contains(label(node.getName())));
    }
}
