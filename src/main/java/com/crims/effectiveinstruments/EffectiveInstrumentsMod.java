package com.crims.effectiveinstruments;

import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.command.EICommands;
import com.crims.effectiveinstruments.compat.genshin.GenshinInstrumentsCompat;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat;
import com.crims.effectiveinstruments.config.EIClientConfig;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.SyncAuraCatalogS2CPacket;
import com.crims.effectiveinstruments.particle.EIParticleTypes;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.spell.PerformanceSpellScheduler;
import com.crims.effectiveinstruments.spell.StopReason;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;

@Mod(EffectiveInstrumentsMod.MODID)
public class EffectiveInstrumentsMod {
    public static final String MODID = "effectiveinstruments";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EffectiveInstrumentsMod() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        modEventBus.addListener(this::commonSetup);

        EIParticleTypes.PARTICLE_TYPES.register(modEventBus);

        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, EIServerConfig.SPEC,
                "effective_instruments/server.toml");
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, EIClientConfig.SPEC,
                "effective_instruments/client.toml");

        // Register Forge-bus listeners. ServerAboutToStartEvent is the earliest
        // point at which the SERVER config spec is guaranteed to be loaded —
        // any code that reads EIServerConfig.X.get() at common-setup time runs
        // before that, so we defer config-dependent work to onServerAboutToStart.
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(this::onServerAboutToStart);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(this::onDatapackSync);
        // 1.7.0: shipped presets, mappings and durability are datapack data.
        MinecraftForge.EVENT_BUS.addListener(this::onAddReloadListener);

        // 1.7.0: every registry publish (reload, provider refresh) invalidates live
        // spell performances and their EI-owned fields — cooldown locks are kept in
        // the ledger — and pushes the new server-resolved catalog to every client.
        AuraRegistry.addListener(change -> {
            if (change.reason() == AuraRegistry.ChangeReason.RELOAD
                    || change.reason() == AuraRegistry.ChangeReason.PROVIDER_REFRESH) {
                PerformanceSpellScheduler.invalidateAll(StopReason.RELOAD);
            }
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null && server.isSameThread() && change.reason() != AuraRegistry.ChangeReason.BOOT) {
                EIPacketHandler.sendToAll(SyncAuraCatalogS2CPacket.fromServer());
                EIPacketHandler.sendToAll(com.crims.effectiveinstruments.network.packet.SyncInstrumentDataS2CPacket.fromServer());
                // 1.7.0 / 1.8.0: re-resolve every running choice and invalidate stale pattern authorizations.
                com.crims.effectiveinstruments.aura.AuraManager.reconcileAll(server);
                com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler.reconcileAll(server);
            }
        });

        // Warn about old config files from before the subfolder migration
        checkOldConfigMigration();

        LOGGER.info("Effective Instruments initializing");
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            EIPacketHandler.register();
            // 1.7.0: no data is read here. Datapacks load with the world and the
            // registry is built at ServerAboutToStartEvent, once the SERVER config
            // (allowConfigOverrides, durability defaults, …) is available.
            // 1.5.0: Genshin Instruments and Immersive Melodies are now both
            // optional backends. Each compat init is a no-op when its mod is
            // absent; the dual-absence warn below tells admins to install one
            // of them so EI's gameplay features actually do something.
            GenshinInstrumentsCompat.initCommon();
            ImmersiveMelodiesCompat.init();
            // 1.7.0: Iron's Spells summon compat + spell provider. Independent of the
            // NPC framework switches; a no-op when Iron's is absent. (The summon
            // performer adapter's bootstrap below calls the same idempotent init.)
            com.crims.effectiveinstruments.compat.irons_spellbooks.IronsSpellbooksCompat.initCommon();
            if (!GenshinInstrumentsCompat.isAvailable() && !ImmersiveMelodiesCompat.isAvailable()) {
                LOGGER.warn("No supported instrument backend detected. Install Genshin Instruments " +
                        "or Immersive Melodies to activate Effective Instruments gameplay features.");
            }
            // 1.6.0: discover per-mod NPC performer adapters via ServiceLoader.
            // Adapter providers ship as META-INF/services entries; each one
            // registers its OwnerProvider/FactionProvider + Forge bus listeners
            // during bootstrap. Phase 0 ships zero adapters; later phases add 22.
            PerformerRegistry.discover();
            PerformerRegistry.bootstrapAll(FMLJavaModLoadingContext.get().getModEventBus());
        });
    }

    private void onServerStopping(final ServerStoppingEvent event) {
        // Discard EI-owned native fields before the final world save so none are
        // persisted as dormant, unfiltered native entities.
        PerformanceSpellScheduler.onServerStopping();
    }

    private void onDatapackSync(final OnDatapackSyncEvent event) {
        // getPlayer() == null: a /reload (or /datapack) finished, after every reload
        // listener ran. Rebuild from the new datapack data when ours changed, else
        // re-resolve the catalog for Iron's spell configuration. Either publish
        // resyncs every client.
        if (event.getPlayer() == null) {
            if (com.crims.effectiveinstruments.data.AuraDataReloadListener.consumePendingRebuild()) {
                AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
            } else {
                AuraRegistry.resolveCatalog(AuraRegistry.ChangeReason.PROVIDER_REFRESH);
            }
        }
    }

    private void onAddReloadListener(final net.minecraftforge.event.AddReloadListenerEvent event) {
        event.addListener(new com.crims.effectiveinstruments.data.AuraDataReloadListener());
    }

    private void onServerStopped(final net.minecraftforge.event.server.ServerStoppedEvent event) {
        // 1.7.0 (§2.3): runtime and data state are server-scoped. A second world
        // opened in the same JVM starts from nothing.
        com.crims.effectiveinstruments.aura.AuraManager.clearForServerStop();
        com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler.clearForServerStop();
        com.crims.effectiveinstruments.event.StationaryInstrumentNoteService.clearForServerStop();
        com.crims.effectiveinstruments.aura.EffectLedger.clear();
        com.crims.effectiveinstruments.performer.ai.PerformanceAdmission.clear();
        com.crims.effectiveinstruments.performer.ai.GoalInstaller.clear();
        com.crims.effectiveinstruments.performer.ai.CompanionSettings.clearTransient();
        com.crims.effectiveinstruments.aura.PerformanceStatusTracker.clear();
        com.crims.effectiveinstruments.aura.DuetDirector.clear();
        AuraRegistry.clearForServerStop();
        com.crims.effectiveinstruments.data.AuraDataSources.clear();
        com.crims.effectiveinstruments.data.WorldMappingOverrides.unload();
        com.crims.effectiveinstruments.data.WorldPatternSeed.unload();
    }

    private void onServerAboutToStart(final ServerAboutToStartEvent event) {
        // SERVER-config-dependent tail of registry init. Runs once per world
        // load (and again on /effectiveinstruments reload, which calls both
        // halves). Order matters: refresh the registry's config-derived caches
        // first, then flush InstrumentDurability so the next stack hover picks
        // up the just-loaded DURABILITY_DEFAULT_MAX value.
        com.crims.effectiveinstruments.data.WorldPatternSeed.load(event.getServer());
        com.crims.effectiveinstruments.data.WorldMappingOverrides.load(event.getServer());
        AuraRegistry.rebuild(AuraRegistry.ChangeReason.CONFIG_RESOLVED);
        InstrumentDurability.invalidateEntryCache();
        EIServerConfig.warnDeprecated();
    }

    private void onRegisterCommands(final RegisterCommandsEvent event) {
        EICommands.register(event.getDispatcher());
    }

    private void checkOldConfigMigration() {
        Path configDir = FMLPaths.CONFIGDIR.get();
        Path oldServer = configDir.resolve("effectiveinstruments-server.toml");
        Path oldClient = configDir.resolve("effectiveinstruments-client.toml");
        if (Files.exists(oldServer) || Files.exists(oldClient)) {
            LOGGER.warn("==========================================================");
            LOGGER.warn("Effective Instruments config files have moved!");
            LOGGER.warn("Old location: config/effectiveinstruments-*.toml");
            LOGGER.warn("New location: config/effective_instruments/*.toml");
            LOGGER.warn("Please migrate your settings and delete the old files.");
            LOGGER.warn("==========================================================");
        }
    }
}
