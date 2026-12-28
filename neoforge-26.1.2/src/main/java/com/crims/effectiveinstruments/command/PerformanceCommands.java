package com.crims.effectiveinstruments.command;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.AuraSchema;
import com.crims.effectiveinstruments.aura.AuraSelections;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.InstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.MappingAssembler;
import com.crims.effectiveinstruments.aura.MappingTable;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.aura.SelectionRules;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.config.InstrumentDurabilityConfig;
import com.crims.effectiveinstruments.data.AuraDataSources;
import com.crims.effectiveinstruments.data.WorldMappingOverrides;
import com.crims.effectiveinstruments.data.WorldPatternSeed;
import com.crims.effectiveinstruments.melody.ActivationPolicy;
import com.crims.effectiveinstruments.melody.BackendCapabilityMatrix;
import com.crims.effectiveinstruments.melody.HintVisibility;
import com.crims.effectiveinstruments.melody.InstrumentPatternConfig;
import com.crims.effectiveinstruments.melody.NoteDomain;
import com.crims.effectiveinstruments.melody.PatternGenerator;
import com.crims.effectiveinstruments.melody.PatternLatchScope;
import com.crims.effectiveinstruments.melody.PatternSpec;
import com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns;
import com.crims.effectiveinstruments.melody.UnverifiedBackendPolicy;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.InstrumentEligibility;
import com.crims.effectiveinstruments.performer.OwnerResolver;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.performer.ai.CompanionSettings;
import com.crims.effectiveinstruments.performer.ai.PlayInstrumentGoal;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 1.7.0 / 1.8.0 command surface:
 * <ul>
 *   <li>{@code aura [default|off|guide|<aura>]} — any player: inspect the held
 *       instrument's choices, view allowed melodic pattern guides, and choose one.</li>
 *   <li>{@code mapping …} — operators: inspect, stage edits (default, allow, disallow,
 *       policy, fallback, hints, latch, fixed/generated patterns), preview, apply,
 *       discard, remove, undo, export (schema v2 or v3), and manage the world pattern seed.</li>
 *   <li>{@code reset-mappings}, {@code bard}, {@code data}.</li>
 * </ul>
 */
public final class PerformanceCommands {

    /** Staged mapping edits per command source. */
    private record Staged(BuffTier tier, String instrument, String defaultId, List<String> allowed,
                          InstrumentPatternConfig patternConfig) {}

    private static final Map<String, Staged> STAGED = new HashMap<>();

    // --- aura (players) -------------------------------------------------------------------

    public static LiteralArgumentBuilder<CommandSourceStack> aura() {
        return Commands.literal("aura")
                .requires(s -> true)
                .executes(ctx -> auraInspect(ctx.getSource(), false))
                .then(Commands.literal("guide").executes(ctx -> auraInspect(ctx.getSource(), true)))
                .then(Commands.literal("default").executes(ctx -> auraChoose(ctx.getSource(), AuraSelections.Choice.DEFAULT)))
                .then(Commands.literal("off").executes(ctx -> auraChoose(ctx.getSource(), AuraSelections.Choice.OFF)))
                .then(Commands.argument("aura", StringArgumentType.word())
                        .suggests(PerformanceCommands::suggestHeldAuras)
                        .executes(ctx -> auraChoose(ctx.getSource(),
                                AuraSelections.Choice.explicit(StringArgumentType.getString(ctx, "aura")))));
    }

    /** Held (or open) instrument of a player with its tier. */
    private record Held(Identifier instrument, BuffTier tier) {}

    @Nullable
    private static Held held(ServerPlayer player) {
        AuraManager.PlayerAuraState state = AuraManager.getState(player.getUUID());
        if (state != null && state.getSession() != null && state.isInstrumentOpen()) {
            return new Held(state.getSession().instrumentId(), BuffTier.STATIONARY);
        }
        for (ItemStack stack : java.util.List.of(player.getMainHandItem(), player.getOffhandItem())) {
            if (stack.isEmpty()) continue;
            Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id == null) continue;
            if (MobileInstrumentAuraMapping.hasMapping(id)) return new Held(id, BuffTier.MOBILE);
            if (InstrumentEligibility.isStationaryInstrument(stack, id)) return new Held(id, BuffTier.STATIONARY);
        }
        return null;
    }

    private static int auraInspect(CommandSourceStack source, boolean guideOnly) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("Run as a player holding an instrument."));
            return 0;
        }
        Held h = held(player);
        if (h == null) {
            source.sendFailure(Component.translatable("command.effectiveinstruments.aura.no_instrument"));
            return 0;
        }
        AuraSelections.Choice choice = AuraSelections.get(player.level().getServer()).get(player.getUUID(), h.tier(), h.instrument());
        SelectionRules.Outcome out = AuraRegistry.resolveChoice(h.tier(), h.instrument(), choice);
        ResolvedInstrumentPatterns patCfg = AuraRegistry.resolvedPatterns(h.tier(), h.instrument());

        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.aura.header", h.instrument().toString(),
                tierName(h.tier())).withStyle(ChatFormatting.GOLD), false);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.aura.current",
                choice.mode().serializedName(), out.auraId() == null ? "—" : out.auraId(),
                out.reason().name().toLowerCase(Locale.ROOT)).withStyle(ChatFormatting.GRAY), false);

        List<AuraPreset> allowed = AuraRegistry.allowedPresets(h.tier(), table(h.tier()).view(h.instrument()));
        if (!guideOnly) {
            MutableComponent line = Component.literal("");
            line.append(clickable("[Default]", "/effectiveinstruments aura default", ChatFormatting.YELLOW));
            line.append(" ");
            line.append(clickable("[Off]", "/effectiveinstruments aura off", ChatFormatting.WHITE));
            for (AuraPreset p : allowed) {
                line.append(" ");
                line.append(clickable("[" + (p.isOffensive() ? "▼ " : "▲ ") + p.displayName().getString() + "]",
                        "/effectiveinstruments aura " + p.id(), p.isOffensive() ? ChatFormatting.RED : ChatFormatting.GREEN));
            }
            source.sendSuccess(() -> line, false);
        }

        if (patCfg.requiresPattern()) {
            source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.aura.pattern_policy",
                    patCfg.policy().name(), patCfg.domain().id()).withStyle(ChatFormatting.AQUA), false);
            HintVisibility vis = patCfg.hintVisibility();
            boolean isOp = source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
            Map<String, List<String>> activeMap = AuraRegistry.runnablePatternsForSession(h.tier(), h.instrument(), out.auraId());
            for (AuraPreset p : allowed) {
                List<String> seq = patCfg.anyPatternFor(p.id());
                if (seq == null) seq = activeMap.get(p.id());
                if (seq == null) continue;
                final List<String> finalSeq = seq;
                if (vis == HintVisibility.FULL) {
                    source.sendSuccess(() -> Component.literal("  " + (p.isOffensive() ? "▼ " : "▲ ")
                                    + p.displayName().getString() + ": " + String.join(" → ", finalSeq))
                            .withStyle(ChatFormatting.GRAY), false);
                } else if (vis == HintVisibility.PROGRESS_ONLY) {
                    source.sendSuccess(() -> Component.literal("  " + (p.isOffensive() ? "▼ " : "▲ ")
                                    + p.displayName().getString() + ": " + finalSeq.size()
                                    + " ordered notes (memorization mode" + (isOp ? "; OP inspect available via mapping inspect" : "") + ")")
                            .withStyle(ChatFormatting.GRAY), false);
                } else {
                    source.sendSuccess(() -> Component.literal("  " + (p.isOffensive() ? "▼ " : "▲ ")
                                    + p.displayName().getString() + ": hidden sequence")
                            .withStyle(ChatFormatting.DARK_GRAY), false);
                }
            }
            source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.aura.practice_tip")
                    .withStyle(ChatFormatting.DARK_GRAY), false);
        } else if (guideOnly) {
            source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.aura.legacy_mode")
                    .withStyle(ChatFormatting.GRAY), false);
        }

        if (table(h.tier()).get(h.instrument()) == null) {
            source.sendSuccess(() -> Component.translatable("selector.effectiveinstruments.reason.no_mapping")
                    .withStyle(ChatFormatting.DARK_GRAY), false);
        }
        return 1;
    }

    private static int auraChoose(CommandSourceStack source, AuraSelections.Choice choice) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("Run as a player holding an instrument."));
            return 0;
        }
        Held h = held(player);
        if (h == null) {
            source.sendFailure(Component.translatable("command.effectiveinstruments.aura.no_instrument"));
            return 0;
        }
        if (choice.mode() == SelectionMode.EXPLICIT && !accepts(h.tier(), h.instrument(), choice.auraId())) {
            source.sendFailure(Component.translatable("command.effectiveinstruments.aura.not_allowed", choice.auraId(),
                    h.instrument().toString()));
            return 0;
        }
        if (h.tier() == BuffTier.MOBILE) {
            ImmersiveMelodiesAuraHandler.selectMobile(player, h.instrument(), choice);
        } else {
            AuraManager.selectStationary(player, h.instrument(), choice);
        }
        SelectionRules.Outcome out = AuraRegistry.resolveChoice(h.tier(), h.instrument(),
                AuraSelections.get(player.level().getServer()).get(player.getUUID(), h.tier(), h.instrument()));
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.aura.chosen",
                choice.mode().serializedName(), out.auraId() == null ? "—" : out.auraId()), false);
        return 1;
    }

    // --- mapping (operators) ---------------------------------------------------------------

    public static LiteralArgumentBuilder<CommandSourceStack> mapping() {
        LiteralArgumentBuilder<CommandSourceStack> inspect = Commands.literal("inspect");
        LiteralArgumentBuilder<CommandSourceStack> edit = Commands.literal("edit");
        LiteralArgumentBuilder<CommandSourceStack> remove = Commands.literal("remove");
        LiteralArgumentBuilder<CommandSourceStack> export = Commands.literal("export");
        for (BuffTier t : BuffTier.values()) {
            inspect.then(Commands.literal(tierName(t)).then(instrumentArg(t)
                    .executes(ctx -> mappingInspect(ctx.getSource(), t, IdentifierArgument.getId(ctx, "instrument")))));
            edit.then(Commands.literal(tierName(t)).then(instrumentArg(t)
                    .executes(ctx -> mappingEdit(ctx.getSource(), t, IdentifierArgument.getId(ctx, "instrument")))));
            remove.then(Commands.literal(tierName(t)).then(instrumentArg(t)
                    .executes(ctx -> mappingRemove(ctx.getSource(), t, IdentifierArgument.getId(ctx, "instrument")))));
            export.then(Commands.literal(tierName(t)).executes(ctx -> mappingExport(ctx.getSource(), t)));
        }

        LiteralArgumentBuilder<CommandSourceStack> patternNode = Commands.literal("pattern")
                .then(Commands.literal("fixed")
                        .then(Commands.argument("aura", StringArgumentType.word()).suggests(PerformanceCommands::suggestStagedAuras)
                                .then(Commands.argument("notes", StringArgumentType.greedyString())
                                        .executes(ctx -> mappingPatternFixed(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "aura"),
                                                StringArgumentType.getString(ctx, "notes"))))))
                .then(Commands.literal("generated")
                        .then(Commands.argument("aura", StringArgumentType.word()).suggests(PerformanceCommands::suggestStagedAuras)
                                .executes(ctx -> mappingPatternGenerated(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "aura"),
                                        EIServerConfig.defaultGeneratedLengthSafe()))
                                .then(Commands.argument("length", IntegerArgumentType.integer(PatternGenerator.MIN_LENGTH, PatternGenerator.MAX_LENGTH))
                                        .executes(ctx -> mappingPatternGenerated(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "aura"),
                                                IntegerArgumentType.getInteger(ctx, "length"))))))
                .then(Commands.literal("auto")
                        .then(Commands.literal("off").executes(ctx -> mappingPatternAuto(ctx.getSource(), false, PatternGenerator.DEFAULT_LENGTH)))
                        .then(Commands.literal("on")
                                .executes(ctx -> mappingPatternAuto(ctx.getSource(), true, EIServerConfig.defaultGeneratedLengthSafe()))
                                .then(Commands.argument("length", IntegerArgumentType.integer(PatternGenerator.MIN_LENGTH, PatternGenerator.MAX_LENGTH))
                                        .executes(ctx -> mappingPatternAuto(ctx.getSource(), true,
                                                IntegerArgumentType.getInteger(ctx, "length"))))))
                .then(Commands.literal("clear")
                        .executes(ctx -> mappingPatternClear(ctx.getSource(), null))
                        .then(Commands.literal("all").executes(ctx -> mappingPatternClear(ctx.getSource(), null)))
                        .then(Commands.argument("aura", StringArgumentType.word()).suggests(PerformanceCommands::suggestStagedAuras)
                                .executes(ctx -> mappingPatternClear(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "aura")))));

        LiteralArgumentBuilder<CommandSourceStack> seedNode = Commands.literal("seed")
                .executes(ctx -> mappingSeedShow(ctx.getSource()))
                .then(Commands.literal("show").executes(ctx -> mappingSeedShow(ctx.getSource())))
                .then(Commands.literal("reroll").executes(ctx -> mappingSeedReroll(ctx.getSource())))
                .then(Commands.literal("set")
                        .then(Commands.argument("value", StringArgumentType.word())
                                .executes(ctx -> mappingSeedSet(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "value")))));

        return Commands.literal("mapping")
                .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                .then(inspect)
                .then(edit)
                .then(Commands.literal("default")
                        .then(Commands.argument("aura", StringArgumentType.word()).suggests(PerformanceCommands::suggestStagedAuras)
                                .executes(ctx -> mappingDefault(ctx.getSource(), StringArgumentType.getString(ctx, "aura")))))
                .then(Commands.literal("allow")
                        .then(Commands.argument("aura", StringArgumentType.word()).suggests(PerformanceCommands::suggestStagedAuras)
                                .executes(ctx -> mappingAllow(ctx.getSource(), StringArgumentType.getString(ctx, "aura"), true))))
                .then(Commands.literal("disallow")
                        .then(Commands.argument("aura", StringArgumentType.word()).suggests(PerformanceCommands::suggestStagedAuras)
                                .executes(ctx -> mappingAllow(ctx.getSource(), StringArgumentType.getString(ctx, "aura"), false))))
                .then(Commands.literal("policy")
                        .then(Commands.argument("policy", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        List.of("default", "LEGACY_ACTIVITY", "SELECTED_PATTERN", "PATTERN_SELECTS_AURA"), b))
                                .executes(ctx -> mappingPolicy(ctx.getSource(), StringArgumentType.getString(ctx, "policy")))))
                .then(Commands.literal("fallback")
                        .then(Commands.argument("fallback", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        List.of("default", "REQUIRE_MANUAL_VERIFIED", "LEGACY_FALLBACK"), b))
                                .executes(ctx -> mappingFallback(ctx.getSource(), StringArgumentType.getString(ctx, "fallback")))))
                .then(Commands.literal("hints")
                        .then(Commands.argument("visibility", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        List.of("default", "FULL", "PROGRESS_ONLY", "HIDDEN"), b))
                                .executes(ctx -> mappingHints(ctx.getSource(), StringArgumentType.getString(ctx, "visibility")))))
                .then(Commands.literal("latch")
                        .then(Commands.argument("scope", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        List.of("default", "SESSION", "PER_INVOCATION"), b))
                                .executes(ctx -> mappingLatch(ctx.getSource(), StringArgumentType.getString(ctx, "scope")))))
                .then(patternNode)
                .then(seedNode)
                .then(Commands.literal("preview").executes(ctx -> mappingPreview(ctx.getSource())))
                .then(Commands.literal("apply").executes(ctx -> mappingApply(ctx.getSource())))
                .then(Commands.literal("discard").executes(ctx -> {
                    STAGED.remove(key(ctx.getSource()));
                    ctx.getSource().sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.discarded"), false);
                    return 1;
                }))
                .then(remove)
                .then(Commands.literal("undo").executes(ctx -> mappingUndo(ctx.getSource())))
                .then(export);
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, Identifier> instrumentArg(BuffTier t) {
        return Commands.argument("instrument", IdentifierArgument.id())
                .suggests((c, b) -> SharedSuggestionProvider.suggestResource(instrumentKeys(t), b));
    }

    private static int mappingInspect(CommandSourceStack source, BuffTier tier, Identifier instrument) {
        MappingAssembler.Entry e = table(tier).get(instrument);
        ResolvedInstrumentPatterns resolved = AuraRegistry.resolvedPatterns(tier, instrument);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.header", instrument.toString(),
                tierName(tier)).withStyle(ChatFormatting.GOLD), false);
        if (e == null) {
            source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.unmapped")
                    .withStyle(ChatFormatting.GRAY), false);
        } else {
            source.sendSuccess(() -> Component.literal("default=" + e.defaultId() + " allowed=" + e.allowed()), false);
            source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.source", e.source())
                    .withStyle(ChatFormatting.GRAY), false);
        }
        source.sendSuccess(() -> Component.literal("melodic: policy=" + resolved.policy()
                        + " domain=" + resolved.domain().id()
                        + " fallback=" + resolved.unverifiedFallback()
                        + " hints=" + resolved.hintVisibility()
                        + " latch=" + resolved.latchScope())
                .withStyle(ChatFormatting.AQUA), false);
        if (!resolved.allPatterns().isEmpty()) {
            for (Map.Entry<String, List<String>> pe : resolved.allPatterns().entrySet()) {
                boolean runnable = resolved.runnablePatterns().containsKey(pe.getKey());
                source.sendSuccess(() -> Component.literal("  pattern[" + pe.getKey() + "]: "
                                + String.join(" → ", pe.getValue()) + (runnable ? "" : " (inactive)"))
                        .withStyle(runnable ? ChatFormatting.GRAY : ChatFormatting.DARK_GRAY), false);
            }
        }
        JsonObject row = WorldMappingOverrides.row(tier, instrument.toString());
        if (row != null) {
            source.sendSuccess(() -> Component.literal("operator row: " + row).withStyle(ChatFormatting.DARK_AQUA), false);
        }
        return 1;
    }

    private static boolean editsAllowed(CommandSourceStack source) {
        if (EIServerConfig.safe(EIServerConfig.ALLOW_OPERATOR_MAPPING_EDITS, Boolean.TRUE)) return true;
        source.sendFailure(Component.translatable("command.effectiveinstruments.mapping.locked"));
        return false;
    }

    private static int mappingEdit(CommandSourceStack source, BuffTier tier, Identifier instrument) {
        if (!editsAllowed(source)) return 0;
        MappingAssembler.Entry e = table(tier).get(instrument);
        Staged staged = e == null
                ? new Staged(tier, instrument.toString(), "", new ArrayList<>(), InstrumentPatternConfig.NONE)
                : new Staged(tier, instrument.toString(), e.defaultId(), new ArrayList<>(e.allowed()), e.patternConfig());
        STAGED.put(key(source), staged);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.editing",
                instrument.toString(), tierName(tier)), false);
        return mappingPreview(source);
    }

    @Nullable
    private static Staged staged(CommandSourceStack source) {
        Staged s = STAGED.get(key(source));
        if (s == null) source.sendFailure(Component.translatable("command.effectiveinstruments.mapping.no_edit"));
        return s;
    }

    private static int mappingDefault(CommandSourceStack source, String aura) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        List<String> allowed = new ArrayList<>(s.allowed());
        allowed.remove(aura);
        allowed.add(0, aura);
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), aura, allowed, s.patternConfig()));
        return mappingPreview(source);
    }

    private static int mappingAllow(CommandSourceStack source, String aura, boolean allow) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        List<String> allowed = new ArrayList<>(s.allowed());
        InstrumentPatternConfig pcfg = s.patternConfig();
        if (allow) {
            if (!allowed.contains(aura)) allowed.add(aura);
        } else {
            if (aura.equals(s.defaultId())) {
                source.sendFailure(Component.translatable("command.effectiveinstruments.mapping.default_required"));
                return 0;
            }
            allowed.remove(aura);
            if (pcfg.explicitPatterns().containsKey(aura)) {
                Map<String, PatternSpec> nextMap = new LinkedHashMap<>(pcfg.explicitPatterns());
                nextMap.remove(aura);
                pcfg = new InstrumentPatternConfig(pcfg.activationPolicy(), pcfg.unverifiedFallback(),
                        pcfg.hintVisibility(), pcfg.latchScope(), pcfg.declaredDomain(), nextMap, pcfg.autoGenerate());
            }
        }
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), allowed, pcfg));
        return mappingPreview(source);
    }

    private static int mappingPolicy(CommandSourceStack source, String raw) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        ActivationPolicy pol = "default".equalsIgnoreCase(raw) ? null : ActivationPolicy.parseLenient(raw);
        if (!"default".equalsIgnoreCase(raw) && pol == null) {
            source.sendFailure(Component.literal("Unknown activationPolicy '" + raw
                    + "' (expected default, LEGACY_ACTIVITY, SELECTED_PATTERN, or PATTERN_SELECTS_AURA)."));
            return 0;
        }
        InstrumentPatternConfig p = s.patternConfig();
        InstrumentPatternConfig next = new InstrumentPatternConfig(pol, p.unverifiedFallback(), p.hintVisibility(),
                p.latchScope(), p.declaredDomain(), p.explicitPatterns(), p.autoGenerate());
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), s.allowed(), next));
        return mappingPreview(source);
    }

    private static int mappingFallback(CommandSourceStack source, String raw) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        UnverifiedBackendPolicy fb = "default".equalsIgnoreCase(raw) ? null : UnverifiedBackendPolicy.parseLenient(raw);
        if (!"default".equalsIgnoreCase(raw) && fb == null) {
            source.sendFailure(Component.literal("Unknown unverifiedFallback '" + raw
                    + "' (expected default, REQUIRE_MANUAL_VERIFIED, or LEGACY_FALLBACK)."));
            return 0;
        }
        InstrumentPatternConfig p = s.patternConfig();
        InstrumentPatternConfig next = new InstrumentPatternConfig(p.activationPolicy(), fb, p.hintVisibility(),
                p.latchScope(), p.declaredDomain(), p.explicitPatterns(), p.autoGenerate());
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), s.allowed(), next));
        return mappingPreview(source);
    }

    private static int mappingHints(CommandSourceStack source, String raw) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        HintVisibility vis = "default".equalsIgnoreCase(raw) ? null : HintVisibility.parseLenient(raw);
        if (!"default".equalsIgnoreCase(raw) && vis == null) {
            source.sendFailure(Component.literal("Unknown hintVisibility '" + raw
                    + "' (expected default, FULL, PROGRESS_ONLY, or HIDDEN)."));
            return 0;
        }
        InstrumentPatternConfig p = s.patternConfig();
        InstrumentPatternConfig next = new InstrumentPatternConfig(p.activationPolicy(), p.unverifiedFallback(), vis,
                p.latchScope(), p.declaredDomain(), p.explicitPatterns(), p.autoGenerate());
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), s.allowed(), next));
        return mappingPreview(source);
    }

    private static int mappingLatch(CommandSourceStack source, String raw) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        PatternLatchScope latch = "default".equalsIgnoreCase(raw) ? null : PatternLatchScope.parseLenient(raw);
        if (!"default".equalsIgnoreCase(raw) && latch == null) {
            source.sendFailure(Component.literal("Unknown latchScope '" + raw
                    + "' (expected default, SESSION, or PER_INVOCATION)."));
            return 0;
        }
        InstrumentPatternConfig p = s.patternConfig();
        InstrumentPatternConfig next = new InstrumentPatternConfig(p.activationPolicy(), p.unverifiedFallback(),
                p.hintVisibility(), latch, p.declaredDomain(), p.explicitPatterns(), p.autoGenerate());
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), s.allowed(), next));
        return mappingPreview(source);
    }

    private static int mappingPatternFixed(CommandSourceStack source, String aura, String rawNotes) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        NoteDomain domain = s.patternConfig().declaredDomain() != null
                ? s.patternConfig().declaredDomain()
                : NoteDomain.forInstrument(s.instrument(), s.tier());
        String[] parts = rawNotes.trim().split("[\\s,]+");
        if (parts.length < PatternGenerator.MIN_LENGTH || parts.length > PatternGenerator.MAX_LENGTH) {
            source.sendFailure(Component.literal("Pattern length must be between "
                    + PatternGenerator.MIN_LENGTH + " and " + PatternGenerator.MAX_LENGTH + " notes."));
            return 0;
        }
        List<String> normalized = new ArrayList<>(parts.length);
        for (String tok : parts) {
            String norm = domain.normalizeToken(tok);
            if (norm == null) {
                source.sendFailure(Component.literal("Note '" + tok + "' is not valid in domain "
                        + domain.id() + " (playable tokens e.g. " + domain.defaultGeneratorAlphabet() + ")."));
                return 0;
            }
            normalized.add(norm);
        }
        InstrumentPatternConfig p = s.patternConfig();
        Map<String, PatternSpec> map = new LinkedHashMap<>(p.explicitPatterns());
        map.put(aura, PatternSpec.fixed(normalized));
        InstrumentPatternConfig next = new InstrumentPatternConfig(p.activationPolicy(), p.unverifiedFallback(),
                p.hintVisibility(), p.latchScope(), p.declaredDomain(), map, p.autoGenerate());
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), s.allowed(), next));
        return mappingPreview(source);
    }

    private static int mappingPatternGenerated(CommandSourceStack source, String aura, int length) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        InstrumentPatternConfig p = s.patternConfig();
        Map<String, PatternSpec> map = new LinkedHashMap<>(p.explicitPatterns());
        map.put(aura, PatternSpec.generated(length));
        InstrumentPatternConfig next = new InstrumentPatternConfig(p.activationPolicy(), p.unverifiedFallback(),
                p.hintVisibility(), p.latchScope(), p.declaredDomain(), map, p.autoGenerate());
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), s.allowed(), next));
        return mappingPreview(source);
    }

    private static int mappingPatternAuto(CommandSourceStack source, boolean enabled, int length) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        InstrumentPatternConfig p = s.patternConfig();
        InstrumentPatternConfig.GeneratorRule rule = enabled
                ? InstrumentPatternConfig.GeneratorRule.ofLength(length)
                : null;
        InstrumentPatternConfig next = new InstrumentPatternConfig(p.activationPolicy(), p.unverifiedFallback(),
                p.hintVisibility(), p.latchScope(), p.declaredDomain(), p.explicitPatterns(), rule);
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), s.allowed(), next));
        return mappingPreview(source);
    }

    private static int mappingPatternClear(CommandSourceStack source, @Nullable String aura) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        InstrumentPatternConfig p = s.patternConfig();
        Map<String, PatternSpec> map = new LinkedHashMap<>(p.explicitPatterns());
        InstrumentPatternConfig.GeneratorRule rule = p.autoGenerate();
        if (aura == null) {
            map.clear();
            rule = null;
        } else {
            map.remove(aura);
        }
        InstrumentPatternConfig next = new InstrumentPatternConfig(p.activationPolicy(), p.unverifiedFallback(),
                p.hintVisibility(), p.latchScope(), p.declaredDomain(), map, rule);
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), s.allowed(), next));
        return mappingPreview(source);
    }

    private static int mappingSeedShow(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("World pattern seed fingerprint: "
                        + WorldPatternSeed.shortFingerprint()
                        + " (persisted=" + WorldPatternSeed.isPersisted()
                        + ", algo=v" + PatternGenerator.ALGORITHM_VERSION + ")")
                .withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    private static int mappingSeedReroll(CommandSourceStack source) {
        if (!editsAllowed(source)) return 0;
        try {
            WorldPatternSeed.reroll(source.getTextName());
        } catch (Exception e) {
            source.sendFailure(Component.literal("Failed to reroll pattern seed: " + e.getMessage()));
            return 0;
        }
        AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.seed_rerolled",
                WorldPatternSeed.shortFingerprint()).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int mappingSeedSet(CommandSourceStack source, String raw) {
        if (!editsAllowed(source)) return 0;
        long parsed;
        try {
            String trimmed = raw.trim();
            if (trimmed.startsWith("0x") || trimmed.startsWith("0X")) {
                parsed = Long.parseUnsignedLong(trimmed.substring(2), 16);
            } else {
                parsed = Long.parseLong(trimmed);
            }
        } catch (NumberFormatException e) {
            source.sendFailure(Component.literal("Invalid seed '" + raw + "' (use a signed 64-bit integer or 0x<hex>)."));
            return 0;
        }
        try {
            WorldPatternSeed.setSeed(parsed, source.getTextName());
        } catch (Exception e) {
            source.sendFailure(Component.literal("Failed to save pattern seed: " + e.getMessage()));
            return 0;
        }
        AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.seed_set",
                WorldPatternSeed.shortFingerprint()).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /** Validate a staged edit exactly as the registry would; returns the problems. */
    private static List<String> validate(Staged s) {
        List<String> problems = new ArrayList<>();
        if (s.defaultId().isEmpty()) {
            problems.add("no default aura set");
            return problems;
        }
        MappingAssembler.Report report = new MappingAssembler.Report();
        Map<String, MappingAssembler.Entry> acc = new LinkedHashMap<>();
        MappingAssembler.apply(acc,
                List.of(new MappingAssembler.Row(s.instrument(), s.defaultId(), s.allowed(), false, s.patternConfig())),
                WorldMappingOverrides.SOURCE_LABEL,
                MappingAssembler.LegacyPolicy.NONE,
                id -> AuraRegistry.getSourceById(id).map(p -> p.supports(s.tier())).orElse(null),
                tierName(s.tier()),
                WorldPatternSeed.currentSeed(),
                EIServerConfig.defaultActivationPolicySafe(),
                EIServerConfig.defaultGeneratedLengthSafe(),
                report);
        problems.addAll(report.problems);
        return problems;
    }

    private static int mappingPreview(CommandSourceStack source) {
        Staged s = staged(source);
        if (s == null) return 0;
        MappingAssembler.Entry current = table(s.tier()).get(Identifier.parse(s.instrument()));
        source.sendSuccess(() -> Component.literal("current: " + (current == null ? "(unmapped)"
                : current.defaultId() + " " + current.allowed() + "  [" + current.source() + "]")).withStyle(ChatFormatting.GRAY), false);
        source.sendSuccess(() -> Component.literal("staged:  " + s.defaultId() + " " + s.allowed()
                        + (s.patternConfig().hasOverrides() ? " " + describePatternConfig(s) : ""))
                .withStyle(ChatFormatting.AQUA), false);
        List<String> problems = validate(s);
        if (problems.isEmpty()) {
            // Show resolved preview sequences when pattern invocation is active on the staged row.
            ActivationPolicy effPol = s.patternConfig().effectivePolicy(EIServerConfig.defaultActivationPolicySafe());
            if (effPol.requiresPattern() || s.patternConfig().hasOverrides()) {
                NoteDomain dom = s.patternConfig().declaredDomain() != null
                        ? s.patternConfig().declaredDomain()
                        : NoteDomain.forInstrument(s.instrument(), s.tier());
                PatternGenerator.GenerationResult gen = PatternGenerator.resolve(
                        WorldPatternSeed.currentSeed(), tierName(s.tier()), s.instrument(), dom,
                        s.allowed(), s.patternConfig(), effPol, EIServerConfig.defaultGeneratedLengthSafe());
                if (gen instanceof PatternGenerator.GenerationResult.Ok ok && !ok.patterns().isEmpty()) {
                    for (Map.Entry<String, List<String>> pe : ok.patterns().entrySet()) {
                        source.sendSuccess(() -> Component.literal("  preview[" + pe.getKey() + "]: "
                                + String.join(" → ", pe.getValue())).withStyle(ChatFormatting.DARK_AQUA), false);
                    }
                }
            }
            source.sendSuccess(() -> clickable("[apply]", "/effectiveinstruments mapping apply", ChatFormatting.GREEN)
                    .append(" ").append(clickable("[discard]", "/effectiveinstruments mapping discard", ChatFormatting.GRAY)), false);
        } else {
            for (String p : problems) source.sendFailure(Component.literal("  " + p));
        }
        return problems.isEmpty() ? 1 : 0;
    }

    private static String describePatternConfig(Staged s) {
        InstrumentPatternConfig p = s.patternConfig();
        StringBuilder sb = new StringBuilder("{");
        if (p.activationPolicy() != null) sb.append("policy=").append(p.activationPolicy()).append(' ');
        if (p.unverifiedFallback() != null) sb.append("fallback=").append(p.unverifiedFallback()).append(' ');
        if (p.hintVisibility() != null) sb.append("hints=").append(p.hintVisibility()).append(' ');
        if (p.latchScope() != null) sb.append("latch=").append(p.latchScope()).append(' ');
        if (!p.explicitPatterns().isEmpty()) sb.append("patterns=").append(p.explicitPatterns().keySet()).append(' ');
        if (p.autoGenerate() != null) sb.append("autoGen=").append(p.autoGenerate().enabled());
        return sb.toString().trim() + "}";
    }

    private static int mappingApply(CommandSourceStack source) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        List<String> problems = validate(s);
        if (!problems.isEmpty()) {
            for (String p : problems) source.sendFailure(Component.literal("  " + p));
            return 0;
        }
        JsonObject row = MappingAssembler.toJson(s.defaultId(), s.allowed(), s.patternConfig());
        try {
            WorldMappingOverrides.put(s.tier(), s.instrument(), row, source.getTextName());
        } catch (Exception e) {
            source.sendFailure(Component.literal("Could not save the override: " + e.getMessage()));
            return 0;
        }
        STAGED.remove(key(source));
        AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.applied", s.instrument(),
                tierName(s.tier())).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int mappingRemove(CommandSourceStack source, BuffTier tier, Identifier instrument) {
        if (!editsAllowed(source)) return 0;
        if (WorldMappingOverrides.row(tier, instrument.toString()) == null) {
            source.sendFailure(Component.translatable("command.effectiveinstruments.mapping.no_override"));
            return 0;
        }
        try {
            WorldMappingOverrides.put(tier, instrument.toString(), null, source.getTextName());
        } catch (Exception e) {
            source.sendFailure(Component.literal("Could not save: " + e.getMessage()));
            return 0;
        }
        AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.removed", instrument.toString()), true);
        return 1;
    }

    private static int mappingUndo(CommandSourceStack source) {
        if (!editsAllowed(source)) return 0;
        try {
            if (!WorldMappingOverrides.undo()) {
                source.sendFailure(Component.translatable("command.effectiveinstruments.mapping.nothing_to_undo"));
                return 0;
            }
        } catch (Exception e) {
            source.sendFailure(Component.literal("Could not save: " + e.getMessage()));
            return 0;
        }
        AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.undone"), true);
        return 1;
    }

    private static int mappingExport(CommandSourceStack source, BuffTier tier) {
        boolean anyPatternOverrides = false;
        for (MappingAssembler.Entry e : table(tier).entries().values()) {
            if (e.patternConfig().hasOverrides()) {
                anyPatternOverrides = true;
                break;
            }
        }
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", anyPatternOverrides
                ? AuraSchema.MAPPING_SUPPORTED_VERSION
                : AuraSchema.MAPPING_VERSION);
        root.addProperty("_comment", "Exported by /effectiveinstruments mapping export. Place in "
                + "data/<namespace>/effectiveinstruments/aura/" + kindDir(tier) + "/<file>.json");
        for (Map.Entry<Identifier, MappingAssembler.Entry> e : table(tier).entries().entrySet()) {
            JsonObject row = MappingAssembler.toJson(
                    e.getValue().defaultId(), e.getValue().allowed(), e.getValue().patternConfig());
            root.add(e.getKey().toString(), row);
        }
        Path out = source.getServer().getWorldPath(LevelResource.ROOT).resolve("effectiveinstruments").resolve("export")
                .resolve(kindDir(tier) + ".json");
        try {
            Files.createDirectories(out.getParent());
            com.crims.effectiveinstruments.util.ConfigIO.writeAtomically(out,
                    new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root));
        } catch (Exception e) {
            source.sendFailure(Component.literal("Export failed: " + e.getMessage()));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.mapping.exported", out.toString()), false);
        return 1;
    }

    // --- reset-mappings -----------------------------------------------------------------------

    public static LiteralArgumentBuilder<CommandSourceStack> resetMappings() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("reset-mappings")
                .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                .executes(ctx -> resetPreview(ctx.getSource(), BuffTier.STATIONARY));
        for (BuffTier tier : BuffTier.values()) {
            root.then(Commands.literal(tierName(tier))
                    .executes(ctx -> resetPreview(ctx.getSource(), tier))
                    .then(Commands.literal("preview").executes(ctx -> resetPreview(ctx.getSource(), tier)))
                    .then(Commands.literal("confirm").executes(ctx -> resetConfirm(ctx.getSource(), tier)))
                    .then(Commands.literal("restore").executes(ctx -> resetRestore(ctx.getSource(), tier))));
        }
        return root;
    }

    private static int resetPreview(CommandSourceStack source, BuffTier tier) {
        MappingTable t = table(tier);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.reset.preview", t.configFile().toString())
                .withStyle(ChatFormatting.GOLD), false);
        for (String line : t.previewConfigReset(id -> AuraRegistry.getSourceById(id).map(p -> p.supports(tier)).orElse(null))) {
            source.sendSuccess(() -> Component.literal("  " + line), false);
        }
        source.sendSuccess(() -> clickable("[confirm]", "/effectiveinstruments reset-mappings " + tierName(tier) + " confirm",
                ChatFormatting.RED), false);
        return 1;
    }

    private static int resetConfirm(CommandSourceStack source, BuffTier tier) {
        try {
            Optional<Path> backup = table(tier).backupAndRemoveConfig();
            if (backup.isEmpty()) {
                source.sendFailure(Component.translatable("command.effectiveinstruments.reset.nothing"));
                return 0;
            }
            AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
            source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.reset.done",
                    backup.get().getFileName().toString()).withStyle(ChatFormatting.GREEN), true);
            return 1;
        } catch (Exception e) {
            source.sendFailure(Component.literal("Reset failed: " + e.getMessage()));
            return 0;
        }
    }

    private static int resetRestore(CommandSourceStack source, BuffTier tier) {
        try {
            Optional<Path> restored = table(tier).restoreLatestBackup();
            if (restored.isEmpty()) {
                source.sendFailure(Component.translatable("command.effectiveinstruments.reset.no_backup"));
                return 0;
            }
            AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
            source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.reset.restored",
                    restored.get().getFileName().toString()).withStyle(ChatFormatting.GREEN), true);
            return 1;
        } catch (Exception e) {
            source.sendFailure(Component.literal("Restore failed: " + e.getMessage()));
            return 0;
        }
    }

    // --- bard (owners / operators) ------------------------------------------------------------

    public static LiteralArgumentBuilder<CommandSourceStack> bard() {
        return Commands.literal("bard")
                .requires(s -> true)
                .then(Commands.argument("entity", EntityArgument.entity())
                        .executes(ctx -> bardInfo(ctx.getSource(), EntityArgument.getEntity(ctx, "entity")))
                        .then(Commands.literal("info").executes(ctx -> bardInfo(ctx.getSource(), EntityArgument.getEntity(ctx, "entity"))))
                        .then(Commands.literal("mode")
                                .then(Commands.literal("automatic").executes(ctx -> bardMode(ctx.getSource(),
                                        EntityArgument.getEntity(ctx, "entity"), CompanionSettings.Mode.AUTOMATIC)))
                                .then(Commands.literal("quiet").executes(ctx -> bardMode(ctx.getSource(),
                                        EntityArgument.getEntity(ctx, "entity"), CompanionSettings.Mode.QUIET))))
                        .then(Commands.literal("play").executes(ctx -> bardPlay(ctx.getSource(), EntityArgument.getEntity(ctx, "entity"))))
                        .then(Commands.literal("aura")
                                .then(Commands.literal("default").executes(ctx -> bardAura(ctx.getSource(),
                                        EntityArgument.getEntity(ctx, "entity"), AuraSelections.Choice.DEFAULT)))
                                .then(Commands.literal("off").executes(ctx -> bardAura(ctx.getSource(),
                                        EntityArgument.getEntity(ctx, "entity"), AuraSelections.Choice.OFF)))
                                .then(Commands.argument("aura", StringArgumentType.word())
                                        .suggests(PerformanceCommands::suggestAllAuras)
                                        .executes(ctx -> bardAura(ctx.getSource(), EntityArgument.getEntity(ctx, "entity"),
                                                AuraSelections.Choice.explicit(StringArgumentType.getString(ctx, "aura")))))));
    }

    /** Owner or operator; ownerless performers are operator-only. */
    private static boolean mayControl(CommandSourceStack source, LivingEntity npc) {
        if (!EIServerConfig.safe(EIServerConfig.NPCS_COMPANION_CONTROLS, Boolean.TRUE)) {
            source.sendFailure(Component.translatable("command.effectiveinstruments.bard.disabled"));
            return false;
        }
        if (source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) return true;
        Optional<UUID> owner = OwnerResolver.ownerOf(npc);
        if (owner.isPresent() && source.getEntity() instanceof ServerPlayer p && owner.get().equals(p.getUUID())) return true;
        source.sendFailure(Component.translatable(owner.isEmpty() ? "command.effectiveinstruments.bard.ownerless"
                : "command.effectiveinstruments.bard.not_owner"));
        return false;
    }

    @Nullable
    private static LivingEntity performerOf(CommandSourceStack source, Entity e) {
        if (e instanceof LivingEntity living && !(e instanceof ServerPlayer)
                && (PerformerRegistry.wrap(living, PerformerTier.STATIONARY).isPresent()
                        || PerformerRegistry.wrap(living, PerformerTier.MOBILE).isPresent())) {
            return living;
        }
        source.sendFailure(Component.translatable("command.effectiveinstruments.bard.not_performer"));
        return null;
    }

    private static int bardInfo(CommandSourceStack source, Entity e) {
        LivingEntity npc = performerOf(source, e);
        if (npc == null) return 0;
        CompanionSettings.Mode mode = CompanionSettings.get(source.getServer()).mode(npc.getUUID());
        String why = PlayInstrumentGoal.inhibitionOf(npc.getUUID());
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.bard.info", npc.getDisplayName(),
                mode.serializedName(), why == null ? "—" : why), false);
        for (Map.Entry<String, AuraSelections.Choice> c : AuraSelections.get(source.getServer()).describe(npc.getUUID()).entrySet()) {
            source.sendSuccess(() -> Component.literal("  " + c.getKey() + ": " + c.getValue().mode().serializedName()
                    + (c.getValue().auraId() == null ? "" : " " + c.getValue().auraId())), false);
        }
        return 1;
    }

    private static int bardMode(CommandSourceStack source, Entity e, CompanionSettings.Mode mode) {
        LivingEntity npc = performerOf(source, e);
        if (npc == null || !mayControl(source, npc)) return 0;
        CompanionSettings.get(source.getServer()).setMode(npc.getUUID(), mode);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.bard.mode_set", npc.getDisplayName(),
                mode.serializedName()), false);
        return 1;
    }

    private static int bardPlay(CommandSourceStack source, Entity e) {
        LivingEntity npc = performerOf(source, e);
        if (npc == null || !mayControl(source, npc)) return 0;
        CompanionSettings.requestPhrase(npc.getUUID(), npc.level().getGameTime());
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.bard.play_requested", npc.getDisplayName()), false);
        return 1;
    }

    private static int bardAura(CommandSourceStack source, Entity e, AuraSelections.Choice choice) {
        LivingEntity npc = performerOf(source, e);
        if (npc == null || !mayControl(source, npc)) return 0;
        ItemStack stack = ItemStack.EMPTY;
        PerformerTier tier = null;
        for (PerformerTier t : PerformerTier.values()) {
            Optional<IAuraPerformer> perf = PerformerRegistry.wrap(npc, t);
            if (perf.isPresent() && InstrumentEligibility.isPlayable(perf.get().instrumentStack(), t)) {
                stack = perf.get().instrumentStack();
                tier = t;
                break;
            }
        }
        if (tier == null || stack.isEmpty()) {
            source.sendFailure(Component.translatable("command.effectiveinstruments.bard.no_instrument"));
            return 0;
        }
        BuffTier buffTier = tier == PerformerTier.MOBILE ? BuffTier.MOBILE : BuffTier.STATIONARY;
        Identifier instrument = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (choice.mode() == SelectionMode.EXPLICIT && !accepts(buffTier, instrument, choice.auraId())) {
            source.sendFailure(Component.translatable("command.effectiveinstruments.aura.not_allowed", choice.auraId(),
                    String.valueOf(instrument)));
            return 0;
        }
        AuraSelections.get(source.getServer()).set(npc.getUUID(), buffTier, instrument, choice);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.bard.aura_set", npc.getDisplayName(),
                choice.mode().serializedName() + (choice.auraId() == null ? "" : " " + choice.auraId())), false);
        return 1;
    }

    // --- data (operators) --------------------------------------------------------------------------

    public static LiteralArgumentBuilder<CommandSourceStack> data() {
        return Commands.literal("data").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)).executes(ctx -> {
            CommandSourceStack s = ctx.getSource();
            AuraRegistry.DataReport r = AuraRegistry.lastReport();
            s.sendSuccess(() -> Component.translatable("command.effectiveinstruments.data.header", AuraRegistry.revision())
                    .withStyle(ChatFormatting.GOLD), false);
            s.sendSuccess(() -> Component.literal("datapack files: presets=" + AuraDataSources.documents(AuraDataSources.Kind.PRESETS).size()
                    + " instrument_map=" + AuraDataSources.documents(AuraDataSources.Kind.INSTRUMENT_MAP).size()
                    + " mobile_instrument_map=" + AuraDataSources.documents(AuraDataSources.Kind.MOBILE_INSTRUMENT_MAP).size()
                    + " durability=" + AuraDataSources.documents(AuraDataSources.Kind.DURABILITY).size()), false);
            s.sendSuccess(() -> Component.literal("config overrides " + (r.configOverrides() ? "ON" : "off")
                    + " | operator edits " + (r.operatorEdits() ? "ON" : "off")
                    + " (stationary rows " + WorldMappingOverrides.rowCount(BuffTier.STATIONARY)
                    + ", mobile rows " + WorldMappingOverrides.rowCount(BuffTier.MOBILE)
                    + ", undo history " + WorldMappingOverrides.historySize() + ")"), false);
            int statPatterned = 0;
            for (Identifier id : InstrumentAuraMapping.table().entries().keySet()) {
                if (AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, id).requiresPattern()) statPatterned++;
            }
            int mobPatterned = 0;
            for (Identifier id : MobileInstrumentAuraMapping.table().entries().keySet()) {
                if (AuraRegistry.resolvedPatterns(BuffTier.MOBILE, id).requiresPattern()) mobPatterned++;
            }
            final int fStatPat = statPatterned, fMobPat = mobPatterned;
            s.sendSuccess(() -> Component.literal("presets=" + AuraRegistry.getAllPresets().size()
                    + " stationary mappings=" + InstrumentAuraMapping.getMappingCount() + " (" + fStatPat + " pattern)"
                    + " mobile mappings=" + MobileInstrumentAuraMapping.getMappingCount() + " (" + fMobPat + " pattern)"
                    + " durability rows=" + InstrumentDurabilityConfig.getEntryCount()), false);
            s.sendSuccess(() -> Component.literal("melodic invocation: defaultPolicy=" + EIServerConfig.defaultActivationPolicySafe()
                    + " unverifiedFallback=" + EIServerConfig.unverifiedBackendPolicySafe()
                    + " npcPolicy=" + EIServerConfig.npcPatternPolicySafe()
                    + " seed=" + WorldPatternSeed.shortFingerprint()
                    + " (persisted=" + WorldPatternSeed.isPersisted() + ")").withStyle(ChatFormatting.AQUA), false);
            s.sendSuccess(() -> Component.literal("capabilities: " + BackendCapabilityMatrix.summaryLine())
                    .withStyle(ChatFormatting.GRAY), false);
            s.sendSuccess(() -> Component.literal("problems=" + r.problems().size() + " notes=" + r.notes().size()
                    + " skipped=" + r.skipped().size()).withStyle(r.problems().isEmpty() ? ChatFormatting.GREEN : ChatFormatting.RED), false);
            for (String p : r.problems().subList(0, Math.min(15, r.problems().size()))) {
                s.sendSuccess(() -> Component.literal("  " + p).withStyle(ChatFormatting.RED), false);
            }
            for (String n : r.notes().subList(0, Math.min(10, r.notes().size()))) {
                s.sendSuccess(() -> Component.literal("  " + n).withStyle(ChatFormatting.GRAY), false);
            }
            return 1;
        });
    }

    // --- helpers ------------------------------------------------------------------------------------

    private static MappingTable table(BuffTier tier) {
        return tier == BuffTier.MOBILE ? MobileInstrumentAuraMapping.table() : InstrumentAuraMapping.table();
    }

    private static String tierName(BuffTier tier) {
        return tier == BuffTier.MOBILE ? "mobile" : "stationary";
    }

    private static String kindDir(BuffTier tier) {
        return tier == BuffTier.MOBILE ? "mobile_instrument_map" : "instrument_map";
    }

    private static boolean accepts(BuffTier tier, @Nullable Identifier instrument, @Nullable String auraId) {
        if (auraId == null) return false;
        Map<String, SelectionRules.PresetView> views = AuraRegistry.presetViews();
        return SelectionRules.accepts(tier, auraId, table(tier).view(instrument), views, views.values());
    }

    private static List<Identifier> instrumentKeys(BuffTier tier) {
        return new ArrayList<>(table(tier).entries().keySet());
    }

    private static String key(CommandSourceStack source) {
        return source.getEntity() != null ? source.getEntity().getStringUUID() : source.getTextName();
    }

    private static MutableComponent clickable(String text, String command, ChatFormatting color) {
        return Component.literal(text).withStyle(Style.EMPTY.withColor(color)
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(command))));
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestHeldAuras(
            CommandContext<CommandSourceStack> ctx, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        if (ctx.getSource().getEntity() instanceof ServerPlayer p) {
            Held h = held(p);
            if (h != null) {
                List<String> ids = new ArrayList<>();
                for (AuraPreset a : AuraRegistry.allowedPresets(h.tier(), table(h.tier()).view(h.instrument()))) ids.add(a.id());
                return SharedSuggestionProvider.suggest(ids, b);
            }
        }
        return b.buildFuture();
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestStagedAuras(
            CommandContext<CommandSourceStack> ctx, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        Staged s = STAGED.get(key(ctx.getSource()));
        List<String> ids = new ArrayList<>();
        for (AuraPreset a : AuraRegistry.getAllPresets()) {
            if (s == null || a.supports(s.tier())) ids.add(a.id());
        }
        return SharedSuggestionProvider.suggest(ids, b);
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestAllAuras(
            CommandContext<CommandSourceStack> ctx, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        List<String> ids = new ArrayList<>();
        for (AuraPreset a : AuraRegistry.getEnabledPresets()) ids.add(a.id());
        return SharedSuggestionProvider.suggest(ids, b);
    }

    private PerformanceCommands() {}
}
