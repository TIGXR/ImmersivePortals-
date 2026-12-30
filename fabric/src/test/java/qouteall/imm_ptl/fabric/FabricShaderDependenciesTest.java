package qouteall.imm_ptl.fabric;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricShaderDependenciesTest {
    @Test
    void developmentShaderModsAcceptEachOther() throws IOException, VersionParsingException {
        JsonObject iris = modMetadata("iris");
        JsonObject sodium = modMetadata("sodium");
        Version irisVersion = Version.parse(iris.get("version").getAsString());
        Version sodiumVersion = Version.parse(sodium.get("version").getAsString());
        String pair = "Iris " + irisVersion + " and Sodium " + sodiumVersion;

        assertFalse(matches(sodium.getAsJsonObject("breaks").get("iris"), irisVersion),
            pair + " conflict according to Sodium's fabric.mod.json");
        assertTrue(matches(iris.getAsJsonObject("depends").get("sodium"), sodiumVersion),
            pair + " do not meet Iris's Sodium requirement");
    }

    private static boolean matches(JsonElement requirement, Version version) throws VersionParsingException {
        Iterable<JsonElement> alternatives = requirement.isJsonArray() ? requirement.getAsJsonArray() : List.of(requirement);
        for (JsonElement alternative : alternatives) {
            if (VersionPredicate.parse(alternative.getAsString()).test(version)) return true;
        }
        return false;
    }

    private static JsonObject modMetadata(String id) throws IOException {
        var resources = FabricShaderDependenciesTest.class.getClassLoader().getResources("fabric.mod.json");
        while (resources.hasMoreElements()) {
            try (var input = resources.nextElement().openStream();
                 var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                JsonObject metadata = JsonParser.parseReader(reader).getAsJsonObject();
                if (id.equals(metadata.get("id").getAsString())) return metadata;
            }
        }
        throw new AssertionError("No fabric.mod.json found for " + id);
    }
}
