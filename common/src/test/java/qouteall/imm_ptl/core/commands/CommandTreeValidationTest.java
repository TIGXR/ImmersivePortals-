package qouteall.imm_ptl.core.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.PermissionProviderCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import qouteall.dimlib.DimsCommand;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Validates that every Immersive Portals & DimLib command tree conforms to MC 26.4's
 * {@link SuggestionBox#fromFullTree(CommandDispatcher)} contract:
 * <ul>
 *   <li>Every {@code .requires(...)} predicate is either the default predicate or a {@link PermissionProviderCheck}</li>
 *   <li>Every argument node uses a {@link SerializableArgument} wrapper accepted by {@link SerializableArgument#castOrThrow}</li>
 * </ul>
 */
class CommandTreeValidationTest {
    private static boolean minecraftBootstrapped = false;

    @BeforeAll
    static void bootstrapMinecraft() {
        try {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            minecraftBootstrapped = true;
        }
        catch (Throwable t) {
            // NeoForge's patched FeatureFlags.<clinit> requires a live FMLLoader outside moddev game tests.
            // Full SuggestionBox.fromFullTree() runs on :common:test and :fabric:test; bytecode + custom-arg
            // checks below still run unconditionally on :neoforge:test as well.
            minecraftBootstrapped = false;
        }
    }

    @Test
    void dimsPortalAndClientDebugCommandTreesPassMc26_4SuggestionBoxValidation() {
        Assumptions.assumeTrue(
            minecraftBootstrapped,
            "Minecraft Bootstrap requires live FMLLoader in NeoForge unit tests; verified in :common and :fabric"
        );
        CommandDispatcher<CommandSourceStack> serverDispatcher = new CommandDispatcher<>();
        DimsCommand.register(serverDispatcher);
        PortalCommand.register(serverDispatcher, null);

        // Must have registered both /dims and /portal root trees
        assertNotNull(serverDispatcher.getRoot().getChild("dims"), "/dims root node missing");
        assertNotNull(serverDispatcher.getRoot().getChild("portal"), "/portal root node missing");

        // MC 26.4 SuggestionBox.fromFullTree validates EVERY node predicate via CommandBox.convertNodePermissionCheck
        // and EVERY argument node via SerializableArgument.castOrThrow.
        SuggestionBox serverBox = assertDoesNotThrow(
            () -> SuggestionBox.fromFullTree(serverDispatcher),
            "DimsCommand and PortalCommand must convert cleanly via SuggestionBox.fromFullTree"
        );
        assertNotNull(serverBox);

        // Also validate ClientDebugCommand (including dev-only subcommands) through SuggestionBox.fromFullTree
        CommandDispatcher<CommandSourceStack> clientDispatcher = new CommandDispatcher<>();
        ClientDebugCommand.devCommandsOverrideForTest = Boolean.TRUE;
        try {
            ClientDebugCommand.register(clientDispatcher, (src, msg) -> {});
        }
        finally {
            ClientDebugCommand.devCommandsOverrideForTest = null;
        }
        assertNotNull(clientDispatcher.getRoot().getChild("imm_ptl_client_debug"), "/imm_ptl_client_debug root node missing");

        SuggestionBox clientBox = assertDoesNotThrow(
            () -> SuggestionBox.fromFullTree(clientDispatcher),
            "ClientDebugCommand must convert cleanly via SuggestionBox.fromFullTree"
        );
        assertNotNull(clientBox);

        // Double-check every argument node across both trees unwraps as a SerializableArgument
        int argCount = countAndVerifySerializableArguments(serverDispatcher.getRoot())
            + countAndVerifySerializableArguments(clientDispatcher.getRoot());
        assertTrue(argCount >= 40, "Expected >= 40 validated argument nodes, found " + argCount);
    }

    @Test
    void customArgumentTypesPassSerializableArgumentCastOrThrow() {
        assertNotNull(SerializableArgument.castOrThrow(AxisArgumentType.instance));
        assertNotNull(SerializableArgument.castOrThrow(SubCommandArgumentType.instance));
        assertNotNull(SerializableArgument.castOrThrow(TimingFunctionArgumentType.instance));
    }

    @Test
    void commandClassesContainNoRawBrigadierPrimitiveArgumentTypes() throws IOException {
        ClassLoader cl = CommandTreeValidationTest.class.getClassLoader();
        for (String cls : List.of(
            "qouteall/dimlib/DimsCommand.class",
            "qouteall/imm_ptl/core/commands/PortalCommand.class",
            "qouteall/imm_ptl/core/commands/PortalAnimationCommand.class",
            "qouteall/imm_ptl/core/commands/PortalDebugCommands.class",
            "qouteall/imm_ptl/core/commands/ClientDebugCommand.class"
        )) {
            try (InputStream is = cl.getResourceAsStream(cls)) {
                assertNotNull(is, "Missing compiled command class: " + cls);
                String raw = new String(is.readAllBytes(), StandardCharsets.ISO_8859_1);
                for (String forbidden : List.of(
                    "com/mojang/brigadier/arguments/StringArgumentType",
                    "com/mojang/brigadier/arguments/IntegerArgumentType",
                    "com/mojang/brigadier/arguments/DoubleArgumentType",
                    "com/mojang/brigadier/arguments/FloatArgumentType",
                    "com/mojang/brigadier/arguments/BoolArgumentType",
                    "com/mojang/brigadier/arguments/LongArgumentType"
                )) {
                    assertFalse(raw.contains(forbidden), cls + " must not reference raw Brigadier " + forbidden);
                }
            }
        }
    }

    private static int countAndVerifySerializableArguments(CommandNode<CommandSourceStack> root) {
        int count = 0;
        Set<CommandNode<CommandSourceStack>> visited = new HashSet<>();
        Deque<CommandNode<CommandSourceStack>> queue = new ArrayDeque<>();
        queue.add(root);
        visited.add(root);
        while (!queue.isEmpty()) {
            CommandNode<CommandSourceStack> node = queue.poll();
            if (node instanceof ArgumentCommandNode<CommandSourceStack, ?> argNode) {
                assertNotNull(
                    SerializableArgument.castOrThrow(argNode.getType()),
                    "Argument node '" + argNode.getName() + "' must wrap a SerializableArgument"
                );
                count++;
            }
            for (CommandNode<CommandSourceStack> child : node.getChildren()) {
                if (visited.add(child)) {
                    queue.add(child);
                }
            }
        }
        return count;
    }
}
