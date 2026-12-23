package com.crims.effectiveinstruments.command;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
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
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.InstrumentEligibility;
import com.crims.effectiveinstruments.performer.OwnerResolver;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.performer.ai.CompanionSettings;
import com.crims.effectiveinstruments.performer.ai.PlayInstrumentGoal;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.arguments.StringArgumentType;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 1.7.0 command surface (handoff §6, §8A, §8B):
 * <ul>
 *   <li>{@code aura [default|off|<aura>]} — any player: inspect the held instrument's
 *       choices (clickable) and choose one. Keyboard-free alternative to the selector.</li>
 *   <li>{@code mapping …} — operators: inspect an instrument's mapping and where it
 *       came from; stage an edit (default / allow / disallow), preview it, apply it to
 *       the world's operator layer, discard it, remove a row, undo the previous apply,
 *       and export the tier's mapping as datapack JSON. Refused while
 *       {@code general.allowOperatorMappingEdits} is false.</li>
 *   <li>{@code reset-mappings [stationary|mobile] [preview|confirm|restore]} —
 *       operators: preview what removing the config override file changes, back it up
 *       and remove it, or restore the newest backup.</li>
 *   <li>{@code bard <entity> [info|mode automatic|quiet|play|aura …]} — the NPC's owner
 *       or an operator (ownerless performers: operators only).</li>
 *   <li>{@code data} — operators: data layers, counts and the last rebuild's problems.</li>
 * </ul>
 */
public final class PerformanceCommands {

    /** Staged mapping edits per command source. */
    private record Staged(BuffTier tier, String instrument, String defaultId, List<String> allowed) {}

    private static final Map<String, Staged> STAGED = new HashMap<>();

    // --- aura (players) -------------------------------------------------------------------

    public static LiteralArgumentBuilder<CommandSourceStack> aura() {
        return Commands.literal("aura")
                .requires(s -> true)
                .executes(ctx -> auraInspect(ctx.getSource()))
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

    private static int auraInspect(CommandSourceStack source) {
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
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.aura.header", h.instrument().toString(),
                tierName(h.tier())).withStyle(ChatFormatting.GOLD), false);
        source.sendSuccess(() -> Component.translatable("command.effectiveinstruments.aura.current",
                choice.mode().serializedName(), out.auraId() == null ? "—" : out.auraId(),
                out.reason().name().toLowerCase(Locale.ROOT)).withStyle(ChatFormatting.GRAY), false);
        MutableComponent line = Component.literal("");
        line.append(clickable("[Default]", "/effectiveinstruments aura default", ChatFormatting.YELLOW));
        line.append(" ");
        line.append(clickable("[Off]", "/effectiveinstruments aura off", ChatFormatting.WHITE));
        List<AuraPreset> allowed = AuraRegistry.allowedPresets(h.tier(), table(h.tier()).view(h.instrument()));
        for (AuraPreset p : allowed) {
            line.append(" ");
            line.append(clickable("[" + (p.isOffensive() ? "▼ " : "▲ ") + p.displayName().getString() + "]",
                    "/effectiveinstruments aura " + p.id(), p.isOffensive() ? ChatFormatting.RED : ChatFormatting.GREEN));
        }
        source.sendSuccess(() -> line, false);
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
        Staged staged = e == null ? new Staged(tier, instrument.toString(), "", new ArrayList<>())
                : new Staged(tier, instrument.toString(), e.defaultId(), new ArrayList<>(e.allowed()));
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
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), aura, allowed));
        return mappingPreview(source);
    }

    private static int mappingAllow(CommandSourceStack source, String aura, boolean allow) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        List<String> allowed = new ArrayList<>(s.allowed());
        if (allow) {
            if (!allowed.contains(aura)) allowed.add(aura);
        } else {
            if (aura.equals(s.defaultId())) {
                source.sendFailure(Component.translatable("command.effectiveinstruments.mapping.default_required"));
                return 0;
            }
            allowed.remove(aura);
        }
        STAGED.put(key(source), new Staged(s.tier(), s.instrument(), s.defaultId(), allowed));
        return mappingPreview(source);
    }

    /** Validate a staged edit exactly as the registry would; returns the problems. */
    private static List<String> validate(Staged s) {
        List<String> problems = new ArrayList<>();
        if (s.defaultId().isEmpty()) {
            problems.add("no default aura set");
            return problems;
        }
        MappingAssembler.Report report = new MappingAssembler.Report();
        Map<String, MappingAssembler.Entry> acc = new java.util.LinkedHashMap<>();
        MappingAssembler.apply(acc, List.of(new MappingAssembler.Row(s.instrument(), s.defaultId(), s.allowed(), false)),
                WorldMappingOverrides.SOURCE_LABEL, MappingAssembler.LegacyPolicy.NONE,
                id -> AuraRegistry.getSourceById(id).map(p -> p.supports(s.tier())).orElse(null), tierName(s.tier()), report);
        problems.addAll(report.problems);
        return problems;
    }

    private static int mappingPreview(CommandSourceStack source) {
        Staged s = staged(source);
        if (s == null) return 0;
        MappingAssembler.Entry current = table(s.tier()).get(Identifier.parse(s.instrument()));
        source.sendSuccess(() -> Component.literal("current: " + (current == null ? "(unmapped)"
                : current.defaultId() + " " + current.allowed() + "  [" + current.source() + "]")).withStyle(ChatFormatting.GRAY), false);
        source.sendSuccess(() -> Component.literal("staged:  " + s.defaultId() + " " + s.allowed())
                .withStyle(ChatFormatting.AQUA), false);
        List<String> problems = validate(s);
        if (problems.isEmpty()) {
            source.sendSuccess(() -> clickable("[apply]", "/effectiveinstruments mapping apply", ChatFormatting.GREEN)
                    .append(" ").append(clickable("[discard]", "/effectiveinstruments mapping discard", ChatFormatting.GRAY)), false);
        } else {
            for (String p : problems) source.sendFailure(Component.literal("  " + p));
        }
        return problems.isEmpty() ? 1 : 0;
    }

    private static int mappingApply(CommandSourceStack source) {
        Staged s = staged(source);
        if (s == null || !editsAllowed(source)) return 0;
        List<String> problems = validate(s);
        if (!problems.isEmpty()) {
            for (String p : problems) source.sendFailure(Component.literal("  " + p));
            return 0;
        }
        JsonObject row = new JsonObject();
        row.addProperty("default", s.defaultId());
        JsonArray allowed = new JsonArray();
        for (String id : s.allowed()) allowed.add(id);
        row.add("allowed", allowed);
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
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 2);
        root.addProperty("_comment", "Exported by /effectiveinstruments mapping export. Place in "
                + "data/<namespace>/effectiveinstruments/aura/" + kindDir(tier) + "/<file>.json");
        for (Map.Entry<Identifier, MappingAssembler.Entry> e : table(tier).entries().entrySet()) {
            JsonObject row = new JsonObject();
            row.addProperty("default", e.getValue().defaultId());
            JsonArray allowed = new JsonArray();
            for (String id : e.getValue().allowed()) allowed.add(id);
            row.add("allowed", allowed);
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
                && PerformerRegistry.wrap(living, PerformerTier.STATIONARY).isPresent()) {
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
            s.sendSuccess(() -> Component.literal("presets=" + AuraRegistry.getAllPresets().size()
                    + " stationary mappings=" + InstrumentAuraMapping.getMappingCount()
                    + " mobile mappings=" + MobileInstrumentAuraMapping.getMappingCount()
                    + " durability rows=" + InstrumentDurabilityConfig.getEntryCount()), false);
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
