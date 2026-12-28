package com.crims.effectiveinstruments;

import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.command.EICommands;
import com.crims.effectiveinstruments.compat.genshin.GenshinInstrumentsCompat;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat;
import com.crims.effectiveinstruments.config.EIClientConfig;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.durability.EIDataComponents;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.SyncAuraCatalogS2CPacket;
import com.crims.effectiveinstruments.particle.EIParticleTypes;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.spell.PerformanceSpellScheduler;
import com.crims.effectiveinstruments.spell.StopReason;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;

@Mod(EffectiveInstrumentsMod.MODID)
public class EffectiveInstrumentsMod {
    public static final String MODID = "effectiveinstruments";
    public static final Logger LOGGER = LogUtils.getLogger();

    private final IEventBus modBus;

    public EffectiveInstrumentsMod(IEventBus modBus, ModContainer container) {
        this.modBus = modBus;
        modBus.addListener(this::commonSetup);
        modBus.addListener(EIPacketHandler::register);

        EIParticleTypes.PARTICLE_TYPES.register(modBus);
        EIDataComponents.DATA_COMPONENTS.register(modBus);

        container.registerConfig(ModConfig.Type.SERVER, EIServerConfig.SPEC,
                "effective_instruments/server.toml");
        container.registerConfig(ModConfig.Type.CLIENT, EIClientConfig.SPEC,
                "effective_instruments/client.toml");

        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(this::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onServerStopped);
        NeoForge.EVENT_BUS.addListener(this::onDatapackSync);
        NeoForge.EVENT_BUS.addListener(this::onAddReloadListener);

        AuraRegistry.addListener(change -> {
            if (change.reason() == AuraRegistry.ChangeReason.RELOAD
                    || change.reason() == AuraRegistry.ChangeReason.PROVIDER_REFRESH) {
                PerformanceSpellScheduler.invalidateAll(StopReason.RELOAD);
            }
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null && server.isSameThread() && change.reason() != AuraRegistry.ChangeReason.BOOT) {
                EIPacketHandler.sendToAll(SyncAuraCatalogS2CPacket.fromServer());
                EIPacketHandler.sendToAll(com.crims.effectiveinstruments.network.packet.SyncInstrumentDataS2CPacket.fromServer());
                com.crims.effectiveinstruments.aura.AuraManager.reconcileAll(server);
                com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler.reconcileAll(server);
            }
        });

        checkOldConfigMigration();
        LOGGER.info("Effective Instruments initializing");
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            GenshinInstrumentsCompat.initCommon();
            ImmersiveMelodiesCompat.init();
            com.crims.effectiveinstruments.compat.irons_spellbooks.IronsSpellbooksCompat.initCommon();
            if (!GenshinInstrumentsCompat.isAvailable() && !ImmersiveMelodiesCompat.isAvailable()) {
                LOGGER.warn("No supported instrument backend detected. Install Genshin Instruments " +
                        "or Immersive Melodies to activate Effective Instruments gameplay features.");
            }
            PerformerRegistry.discover();
            PerformerRegistry.bootstrapAll(modBus);
        });
    }

    private void onServerStopping(final ServerStoppingEvent event) {
        PerformanceSpellScheduler.onServerStopping();
    }

    private void onDatapackSync(final OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) {
            if (com.crims.effectiveinstruments.data.AuraDataReloadListener.consumePendingRebuild()) {
                AuraRegistry.rebuild(AuraRegistry.ChangeReason.RELOAD);
            } else {
                AuraRegistry.resolveCatalog(AuraRegistry.ChangeReason.PROVIDER_REFRESH);
            }
        }
    }

    private void onAddReloadListener(final AddServerReloadListenersEvent event) {
        event.addListener(Identifier.fromNamespaceAndPath(MODID, "aura_data"),
                new com.crims.effectiveinstruments.data.AuraDataReloadListener());
    }

    private void onServerStopped(final ServerStoppedEvent event) {
        com.crims.effectiveinstruments.aura.AuraManager.clearForServerStop();
        com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler.clearForServerStop();
        com.crims.effectiveinstruments.event.StationaryInstrumentNoteService.clearForServerStop();
        com.crims.effectiveinstruments.event.InteractClickDedup.clear();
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
