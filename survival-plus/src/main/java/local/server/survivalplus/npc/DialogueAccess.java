package local.server.survivalplus.npc;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Resolves choices through dialogue branches available at the player's friendship level. */
final class DialogueAccess {
    private DialogueAccess() { }

    static boolean allows(Map<String, Character.Node> nodes, int friendship, String choice) {
        ArrayDeque<String> pending = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        pending.add("start");
        while (!pending.isEmpty()) {
            String key = pending.removeFirst();
            if (!visited.add(key)) continue;
            Character.Node node = nodes.get(key);
            if (node == null) continue;
            for (Character.Option option : node.options()) {
                if (friendship < option.min()) continue;
                if (option.go() != null) {
                    if (!nodes.containsKey(option.go())) continue;
                    if (("goto:" + option.go()).equals(choice)) return true;
                    pending.addLast(option.go());
                } else if (choice.equals(option.action())) {
                    return true;
                }
            }
        }
        return false;
    }
}
