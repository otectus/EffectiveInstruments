package com.crims.effectiveinstruments.command;

import com.crims.effectiveinstruments.aura.AuraApplicator;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.AuraTargetResolver;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.TargetPolicy;
import com.crims.effectiveinstruments.aura.TargetingProfile;
import com.crims.effectiveinstruments.aura.TargetingProfiles;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesFreePlay;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.MobileInstrumentLookup;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.performer.PlayerPerformer;
import com.crims.effectiveinstruments.spell.CatalogResolver;
import com.crims.effectiveinstruments.spell.FieldStats;
import com.crims.effectiveinstruments.spell.PerformanceSpellScheduler;
import com.crims.effectiveinstruments.spell.ProviderStatus;
import com.crims.effectiveinstruments.spell.ResolvedAuraCatalog;
import com.crims.effectiveinstruments.spell.SpellProvider;
import com.crims.effectiveinstruments.spell.SpellProviders;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 1.7.0 spell diagnostics for {@code /effectiveinstruments diagnose},
 * {@code npcs diagnose} and {@code spells}. Output is bounded; operator detail is
 * plain English, player-facing UI uses translation keys elsewhere.
 */
final class SpellDiagnostics {

    private static final int PAGE = 10;
    private static final int MAX_TARGET_SCAN = 64;

    // --- /effectiveinstruments spells ----------------------------------------

    static int runCatalogSummary(CommandSourceStack source) {
        ResolvedAuraCatalog catalog = AuraRegistry.catalog();
        ProviderStatus st = SpellProviders.status();
        line(source, ChatFormatting.GOLD, "=== EI Spell Catalog (revision " + AuraRegistry.revision() + ") ===");
        providerLine(source, st);
        int replaced = 0, custom = 0, unavailable = 0, customized = 0;
        List<String> problems = new ArrayList<>();
        for (ResolvedAuraCatalog.Entry e : catalog.entries().values()) {
            CatalogResolver.Resolution r = e.resolution();
            if (r.kind() == CatalogResolver.Kind.CATALOG_SPELL) replaced++;
            if (r.kind() == CatalogResolver.Kind.CUSTOM_SPELL) custom++;
            if (r.isSpell() && !r.availability().available()) {
                unavailable++;
                if (problems.size() < 8) problems.add(e.source().id() + ": " + r.availability() + " " + r.detail());
            }
            if (r.explanation() == CatalogResolver.Explanation.CUSTOMIZED
                    || r.explanation() == CatalogResolver.Explanation.POLARITY_MISMATCH) {
                customized++;
                if (problems.size() < 8) problems.add(e.source().id() + ": " + r.explanation().detail());
            }
        }
        final int fReplaced = replaced, fCustom = custom, fUnavailable = unavailable, fCustomized = customized;
        line(source, ChatFormatting.GRAY, "Presets: " + catalog.entries().size() + " | shipped defaults replaced in memory: "
                + fReplaced + " | custom spell presets: " + fCustom + " | unavailable spell auras: " + fUnavailable
                + " | customized shipped presets kept as authored: " + fCustomized);
        for (String p : problems) line(source, ChatFormatting.YELLOW, "  " + p);
        line(source, ChatFormatting.GRAY, "Use /effectiveinstruments spells list [page] for every aura.");
        return 1;
    }

    static int runCatalogList(CommandSourceStack source, int page) {
        List<ResolvedAuraCatalog.Entry> entries = new ArrayList<>(AuraRegistry.catalog().entries().values());
        entries.sort((a, b) -> a.source().id().compareTo(b.source().id()));
        int pages = Math.max(1, (entries.size() + PAGE - 1) / PAGE);
        int p = Math.min(Math.max(1, page), pages);
        line(source, ChatFormatting.GOLD, "=== EI Spell Catalog page " + p + "/" + pages + " ===");
        for (int i = (p - 1) * PAGE; i < Math.min(entries.size(), p * PAGE); i++) {
            ResolvedAuraCatalog.Entry e = entries.get(i);
            CatalogResolver.Resolution r = e.resolution();
            String what = r.isSpell() ? r.spellId() + " lvl " + r.level() : "legacy effects";
            ChatFormatting color = r.isSpell() && !r.availability().available() ? ChatFormatting.RED
                    : r.isSpell() ? ChatFormatting.AQUA : ChatFormatting.GRAY;
            // A disabled preset keeps its resolution (it may be re-enabled) but never plays.
            String disabled = e.effective().enabled() ? "" : " [DISABLED]";
            line(source, e.effective().enabled() ? color : ChatFormatting.DARK_GRAY, e.source().id() + " → " + what
                    + " [" + r.kind() + ", " + r.availability() + "]" + disabled + " "
                    + r.explanation().detail() + (r.detail().isEmpty() ? "" : " (" + r.detail() + ")"));
        }
        return 1;
    }

    // --- /effectiveinstruments diagnose ---------------------------------------

    static void diagnosePlayer(CommandSourceStack source, ServerPlayer player) {
        line(source, ChatFormatting.GOLD, "--- Spells (Iron's Spells 'n Spellbooks) ---");
        ProviderStatus st = SpellProviders.status();
        providerLine(source, st);

        AuraManager.PlayerAuraState state = AuraManager.getState(player.getUUID());
        AuraPreset selected = state == null ? null : state.getSelectedAura();
        if (selected != null) auraLine(source, "Stationary aura", selected.id());
        ItemStack mobileStack = MobileInstrumentLookup.find(player);
        AuraPreset mobileAura = null;
        if (!mobileStack.isEmpty()) {
            Identifier id = BuiltInRegistries.ITEM.getKey(mobileStack.getItem());
            if (id != null) mobileAura = MobileInstrumentAuraMapping.resolveFor(player.level().getServer(), player.getUUID(), id);
            if (mobileAura != null) auraLine(source, "Mobile aura", mobileAura.id());
        }

        for (String l : PerformanceSpellScheduler.describe(player.getUUID(), player.level().getServer())) {
            line(source, ChatFormatting.GRAY, l);
        }
        Optional<SpellProvider> provider = SpellProviders.available();
        AuraPreset spellAura = selected != null && selected.isSpell() ? selected
                : mobileAura != null && mobileAura.isSpell() ? mobileAura : null;
        if (provider.isPresent() && spellAura != null && spellAura.spellAction() != null) {
            Identifier spellId = spellAura.spellAction().spellId();
            int nativeCd = provider.get().nativeCooldownRemaining(player, spellId);
            line(source, ChatFormatting.GRAY, "Native shared cooldown " + spellId + ": " + seconds(nativeCd)
                    + " (respectSharedSpellCooldowns=" + EIServerConfig.IRONS_RESPECT_SHARED_SPELL_COOLDOWNS.get() + ")");
            FieldStats fs = provider.get().fieldStats(player.getUUID());
            line(source, ChatFormatting.GRAY, "Owned fields: families=" + fs.families() + " entities=" + fs.entities());
            targetExclusions(source, new PlayerPerformer(player,
                    spellAura == mobileAura ? PerformerTier.MOBILE : PerformerTier.STATIONARY), spellAura,
                    provider.get().nativeRadius(spellId, spellAura.spellAction().spellLevel(), player),
                    spellAura == mobileAura);
        }
        if (ImmersiveMelodiesCompat.isAvailable()) {
            long last = ImmersiveMelodiesAuraHandler.lastVerifiedFreePlayTick(player.getUUID());
            long now = player.level().getGameTime();
            line(source, ChatFormatting.GRAY, "IM free-play evidence: hook " + (ImmersiveMelodiesFreePlay.hookApplied()
                    ? "active" : "UNAVAILABLE") + " (" + ImmersiveMelodiesFreePlay.hookDetail() + "), last verified note: "
                    + (last < 0 ? "never" : (now - last) + "t ago")
                    + " | autoplay (playing=true) held: " + (ImmersiveMelodiesCompat.findActivePlayingStack(player) != null));
        }
        provider.ifPresent(p -> {
            for (String l : p.diagnostics(player.getUUID())) line(source, ChatFormatting.DARK_GRAY, l);
        });
    }

    static void diagnosePerformer(CommandSourceStack source, IAuraPerformer perf) {
        line(source, ChatFormatting.GOLD, "--- Spells ---");
        ProviderStatus st = SpellProviders.status();
        providerLine(source, st);
        for (String l : PerformanceSpellScheduler.describe(perf.entity().getUUID(), perf.entity().level().getServer())) {
            line(source, ChatFormatting.GRAY, l);
        }
        boolean unresolved = perf.ownerUuid().isEmpty()
                && com.crims.effectiveinstruments.performer.OwnerResolver.ownershipUnresolved(perf.entity());
        if (unresolved) line(source, ChatFormatting.YELLOW, "Owner unresolved: offensive spell casts are blocked.");
        SpellProviders.registered().ifPresent(p -> {
            FieldStats fs = p.fieldStats(perf.entity().getUUID());
            line(source, ChatFormatting.GRAY, "Owned fields: families=" + fs.families() + " entities=" + fs.entities());
        });
    }

    // --- Helpers --------------------------------------------------------------

    private static void providerLine(CommandSourceStack source, ProviderStatus st) {
        String mode = configOr(() -> EIServerConfig.IRONS_PROVIDER_MODE.get().name(), "AUTO");
        String res = configOr(() -> EIServerConfig.IRONS_RESOURCE_MODE.get().name(), "INSTRUMENT");
        line(source, st.available() ? ChatFormatting.GREEN : ChatFormatting.YELLOW,
                "Provider: " + (st.installed() ? "installed" : "absent") + ", "
                        + (st.available() ? "available" : "unavailable")
                        + (st.version() != null ? " (" + st.version() + ")" : "")
                        + " | providerMode=" + mode + " resourceMode=" + res
                        + (st.detail().isEmpty() ? "" : " | " + st.detail()));
    }

    private static void auraLine(CommandSourceStack source, String label, String auraId) {
        Optional<ResolvedAuraCatalog.Entry> e = AuraRegistry.resolved(auraId);
        if (e.isEmpty()) {
            line(source, ChatFormatting.GRAY, label + ": " + auraId + " (catalog not resolved)");
            return;
        }
        CatalogResolver.Resolution r = e.get().resolution();
        String what = r.isSpell() ? r.spellId() + " lvl " + r.level() : "legacy effects";
        line(source, r.isSpell() && !r.availability().available() ? ChatFormatting.RED : ChatFormatting.GRAY,
                label + ": " + auraId + " → " + what + " [" + r.kind() + ", " + r.availability() + "] — "
                        + r.explanation().detail() + (r.detail().isEmpty() ? "" : " (" + r.detail() + ")"));
    }

    /** Admitted/excluded counts by reason for living entities within the spell's native radius. */
    private static void targetExclusions(CommandSourceStack source, IAuraPerformer perf, AuraPreset aura,
                                         float radius, boolean mobile) {
        LivingEntity self = perf.entity();
        if (!(self.level() instanceof ServerLevel level) || radius <= 0) return;
        TargetingProfile profile = aura.isOffensive()
                ? (mobile ? TargetingProfiles.mobileOffensive() : TargetingProfiles.offensive())
                : (mobile ? TargetingProfiles.mobilePositive() : TargetingProfiles.positive());
        AABB box = self.getBoundingBox().inflate(radius);
        List<LivingEntity> near = level.getEntitiesOfClass(LivingEntity.class, box);
        int admitted = 0;
        Map<TargetPolicy.Exclusion, Integer> excluded = new EnumMap<>(TargetPolicy.Exclusion.class);
        int scanned = 0;
        for (LivingEntity e : near) {
            if (scanned++ >= MAX_TARGET_SCAN) break;
            if (e.distanceToSqr(self) > (double) radius * radius) continue;
            TargetPolicy.Decision d = AuraTargetResolver.decide(perf, e, profile, AuraApplicator.petAllowlist());
            if (d.admitted()) admitted++;
            else excluded.merge(d.exclusion(), 1, Integer::sum);
        }
        final int fAdmitted = admitted;
        line(source, ChatFormatting.GRAY, "Targets within native radius " + String.format(Locale.ROOT, "%.1f", radius)
                + ": admitted=" + fAdmitted + (excluded.isEmpty() ? "" : " excluded=" + excluded)
                + " (cap " + profile.maxTargetsPerTick() + ")");
    }

    private static String seconds(int ticks) {
        return String.format(Locale.ROOT, "%.1fs", ticks / 20.0);
    }

    private static void line(CommandSourceStack source, ChatFormatting color, String text) {
        source.sendSuccess(() -> Component.literal(text).withStyle(color), false);
    }

    private static <T> T configOr(java.util.function.Supplier<T> read, T fallback) {
        try {
            return read.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }

    private SpellDiagnostics() {}
}
