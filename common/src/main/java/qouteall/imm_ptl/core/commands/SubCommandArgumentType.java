package qouteall.imm_ptl.core.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.platform_specific.IPPlatform;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public class SubCommandArgumentType implements SerializableArgument.ContextFree<String> {
    public static final SubCommandArgumentType INSTANCE = new SubCommandArgumentType();
    public static final SerializableArgument.Type<SubCommandArgumentType> TYPE =
        SerializableArgument.singletonType(INSTANCE);
    public static final ArgumentType<String> instance = INSTANCE.toBrigadier();
    
    @Override
    public SerializableArgument.Type<SubCommandArgumentType> type() {
        return TYPE;
    }
    
    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        String remaining = reader.getRemaining();
        reader.setCursor(reader.getCursor() + remaining.length());
        return remaining;
    }
    
    private static StringRange offset(StringRange range, int offset) {
        return new StringRange(range.getStart() + offset, range.getEnd() + offset);
    }
    
    /**
     * Provide suggestions for the sub-command
     * by creating a new command dispatcher and parse the sub-command.
     * {@link CommandDispatcher#getCompletionSuggestions(ParseResults, int)}
     */
    @Override
    @SuppressWarnings("unchecked")
    public CompletableFuture<Suggestions> listSuggestions(
        CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder
    ) {
        CommandNode<SuggestionContext> rootNode = (CommandNode<SuggestionContext>) context.getRootNode();
        CommandDispatcher<SuggestionContext> commandDispatcher = new CommandDispatcher<>(((RootCommandNode<SuggestionContext>) rootNode));
        
        SuggestionContext source = context.getSource();
        String remaining = builder.getRemaining();
        ParseResults<SuggestionContext> parse = commandDispatcher.parse(remaining, source);
        
        int deltaCursor = remaining.length();
        CompletableFuture<Suggestions> suggestionsFuture = commandDispatcher.getCompletionSuggestions(parse, deltaCursor);
        
        int offset = builder.getStart();
        
        return suggestionsFuture.thenApply(suggestions -> new Suggestions(
            offset(suggestions.getRange(), offset),
            suggestions.getList().stream().map(suggestion -> new Suggestion(
                offset(suggestion.getRange(), offset),
                suggestion.getText(),
                suggestion.getTooltip()
            )).collect(Collectors.toList())
        ));
        
    }
    
    @Override
    public Collection<String> getExamples() {
        return List.of("say hi");
    }
    
    public static String get(final CommandContext<?> context, final String name) {
        return context.getArgument(name, String.class);
    }
    
    public static void init() {
        IPPlatform.get().registerArgumentType(
            McHelper.newResourceLocation("imm_ptl:sub_command_argument_type"),
            TYPE
        );
        
    }
}
