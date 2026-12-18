package local.server.survivalplus.npc;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class VillageScenesTest {
    private YamlConfiguration resource(String name) {
        var stream = getClass().getClassLoader().getResourceAsStream(name);
        assertNotNull(stream, name);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void scenesExtendEveryCharacterWithoutReplacingExistingContent() {
        var characters = resource("characters.yml");
        var scenes = resource("village-scenes.yml");
        for (String id : Set.of("hana", "rin", "yuki", "mika", "sora", "akari", "kaito")) {
            var original = Character.load(id, characters.getConfigurationSection(id), null);
            var extended = original.withScenes(scenes.getConfigurationSection(id));
            assertEquals(original.dialogue().get("start").text(), extended.dialogue().get("start").text(), id);
            assertTrue(DialogueAccess.allows(extended.dialogue(), 0, "goto:scene_start"), id);
            assertTrue(DialogueAccess.allows(extended.dialogue(), 0, "quest"), id);
            assertTrue(DialogueAccess.allows(extended.dialogue(), 0, "scene_quest"), id);
            assertEquals(original.quests().size() + 1, extended.quests().size(), id);
            assertEquals(extended.quests().size(), extended.withScenes(scenes.getConfigurationSection(id)).quests().size(), id);
            for (var node : extended.dialogue().values()) {
                for (var option : node.options()) {
                    if (option.go() != null) assertTrue(extended.dialogue().containsKey(option.go()), id + ": " + option.go());
                }
            }
        }
    }

    @Test
    void customNodesAndQuestsTakePrecedence() {
        var chars = YamlConfiguration.loadConfiguration(new java.io.StringReader("""
                name: Test
                dialogue:
                  start: {text: Original}
                  scene_start: {text: Custom scene}
                quests:
                  - {id: scene_test, type: have, target: STONE, text: Original}
                """));
        var scene = YamlConfiguration.loadConfiguration(new java.io.StringReader("""
                entry: scene_start
                label: News
                dialogue:
                  scene_start: {text: Replacement}
                quests:
                  - {id: scene_test, type: have, target: DIRT, text: Replacement}
                """));
        var extended = Character.load("test", chars, null).withScenes(scene);
        assertEquals("Custom scene", extended.dialogue().get("scene_start").text());
        assertEquals(1, extended.quests().size());
        assertEquals("STONE", extended.quests().getFirst().target());
    }
}
