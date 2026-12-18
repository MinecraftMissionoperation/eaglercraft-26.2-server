package local.server.survivalplus.npc;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DialogueAccessTest {
    private final Map<String, Character.Node> nodes = Map.of(
            "start", new Character.Node("", List.of(
                    new Character.Option("Shop", null, "shop", 0),
                    new Character.Option("Personal", "personal", null, 250))),
            "personal", new Character.Node("", List.of(
                    new Character.Option("Recruit", null, "recruit", 500),
                    new Character.Option("Back", "start", null, 0))),
            "unreachable", new Character.Node("", List.of(new Character.Option("Guide", null, "guide", 0))));

    @Test
    void respectsFriendshipAndReachableBranches() {
        assertTrue(DialogueAccess.allows(nodes, 0, "shop"));
        assertFalse(DialogueAccess.allows(nodes, 249, "goto:personal"));
        assertTrue(DialogueAccess.allows(nodes, 250, "goto:personal"));
        assertFalse(DialogueAccess.allows(nodes, 499, "recruit"));
        assertTrue(DialogueAccess.allows(nodes, 500, "recruit"));
        assertFalse(DialogueAccess.allows(nodes, 1000, "guide"));
        assertFalse(DialogueAccess.allows(nodes, 1000, "goto:unreachable"));
    }
}
