package com.crims.effectiveinstruments.gametest;

import com.crims.effectiveinstruments.api.event.PerformanceSpellCastEvent;
import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraSelections;
import com.crims.effectiveinstruments.aura.InstrumentSession;
import com.crims.effectiveinstruments.compat.irons_spellbooks.IronsSpellbooksOwnerProvider;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.performer.PlayerPerformer;
import com.crims.effectiveinstruments.spell.PerformanceSpellScheduler;
import com.crims.effectiveinstruments.spell.SpellResourceMode;
import io.redspace.ironsspellbooks.api.events.SpellOnCastEvent;
import io.redspace.ironsspellbooks.api.events.SpellPreCastEvent;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import io.redspace.ironsspellbooks.capabilities.magic.SummonManager;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.Vindicator;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static com.crims.effectiveinstruments.gametest.GameTestSupport.effect;
import static com.crims.effectiveinstruments.gametest.GameTestSupport.entities;
import static com.crims.effectiveinstruments.gametest.GameTestSupport.entityType;
import static com.crims.effectiveinstruments.gametest.GameTestSupport.mob;
import static com.crims.effectiveinstruments.gametest.GameTestSupport.pet;
import static com.crims.effectiveinstruments.gametest.GameTestSupport.player;

/**
 * Native Iron's Spells behavior under EI performances, against the real Iron's
 * classes: each test drives EI's production path (instrument open, aura switch,
 * stationary note service, scheduler, provider, executor, hooks) and checks
 * what the native spell actually did to every entity in range.
 *
 * <p>Cast in every arena: the musician at the centre; an ordinary hostile
 * (vindicator: hostile, no sunburn); the musician's own pet (wolf); and an
 * entity in EI's ignore tag (husk, or a tamed cat for support spells), which
 * src/gametest/resources adds to {@code effectiveinstruments:ignore}.
 */
final class IronsSpellGameTests {

    private static final String WINDSONG = "genshinstrument:windsong_lyre";
    private static boolean listening;

    static List<TestFunction> tests() {
        if (!listening) {
            MinecraftForge.EVENT_BUS.register(CastEvents.class);
            listening = true;
        }
        List<TestFunction> tests = new ArrayList<>(List.of(
                ironTest("frostwave_chills_foes_only_and_reopen_keeps_cooldown", 300,
                        IronsSpellGameTests::frostwave),
                ironTest("heat_surge_rends_foes_only", 300, IronsSpellGameTests::heatSurge),
                ironTest("shockwave_spares_allies_and_never_charges_creepers", 300,
                        IronsSpellGameTests::shockwave),
                ironTest("earthquake_field_hits_foes_and_close_removes_only_ei_fields", 400,
                        IronsSpellGameTests::earthquake),
                ironTest("poison_splash_cloud_inherits_policy_and_logout_cleans_up", 500,
                        IronsSpellGameTests::poisonSplash),
                ironTest("healing_circle_heals_allies_only", 400, IronsSpellGameTests::healingCircle),
                ironTest("fortify_shields_allies_only", 300, IronsSpellGameTests::fortify),
                ironTest("cleanse_purges_allies_only", 300, IronsSpellGameTests::cleanse),
                ironTest("pvp_off_protects_other_players", 300, h -> pvp(h, false)),
                ironTest("pvp_on_reaches_other_players", 300, h -> pvp(h, true)),
                ironTest("summon_npc_performs_through_the_scheduler", 400,
                        IronsSpellGameTests::summonPerformer),
                ironTest("native_casts_keep_native_targeting_next_to_ei_fields", 300,
                        IronsSpellGameTests::nativeCoexistence),
                ironTest("ei_fields_never_resume_from_disk", 300, IronsSpellGameTests::orphanReload),
                ironTest("offhand_instrument_casts_native_spell", 300,
                        IronsSpellGameTests::offhandSpellCast),
                ironTest("pre_cast_cancellation_blocks_cast_without_potion_fallback", 240,
                        IronsSpellGameTests::preCastCancelBlocked),
                ironTest("mana_and_instrument_requires_and_consumes_native_mana", 300,
                        IronsSpellGameTests::manaAndInstrumentMode),
                ironTest("summon_owner_provider_resolves_owner", 40,
                        IronsSpellGameTests::summonOwnerProvider),
                ironTest("melodic_pattern_authorizes_spell_warmup_and_respects_cooldown", 360,
                        IronsSpellGameTests::melodicPatternSpellWarmupAndCooldown)
        ));
        if (ModList.get().isLoaded("evenmoreinstruments")) {
            tests.add(ironTest("placed_koto_casts_native_spell", 300,
                    IronsSpellGameTests::placedKotoSpellCast));
        }
        return tests;
    }

    private static TestFunction ironTest(String name, int timeoutTicks, Consumer<GameTestHelper> body) {
        return GameTestSupport.test("irons", name, timeoutTicks, h -> {
            CastEvents.CANCEL_PRE.clear();
            EIServerConfig.IRONS_RESOURCE_MODE.set(SpellResourceMode.INSTRUMENT);
            body.accept(h);
        });
    }

    // --- Offensive spells ---

    private static void frostwave(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-frostwave", 0, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 3, 0);
        Wolf pet = pet(h, EntityType.WOLF, musician, -3, 0);
        Husk ignored = mob(h, EntityType.HUSK, 0, 3);
        MobEffect chilled = effect("irons_spellbooks:chilled");
        h.onEachTick(() -> {
            h.assertFalse(pet.hasEffect(chilled), "Frostwave chilled the musician's own wolf");
            h.assertFalse(ignored.hasEffect(chilled), "Frostwave chilled an entity in the ignore tag");
            h.assertFalse(musician.hasEffect(chilled), "Frostwave chilled its own musician");
            h.assertTrue(CastEvents.casts(musician) <= 1, "a second native cast inside the cooldown");
        });
        Performance perf = Performance.begin(h, musician, WINDSONG, "zephyrs_wrath");
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(foe.hasEffect(chilled), "the hostile was never chilled"))
                .thenExecute(() -> {
                    h.assertTrue(CastEvents.preCasts(musician) == 1 && CastEvents.casts(musician) == 1,
                            "expected one SpellPreCastEvent and one SpellOnCastEvent for one cast, got "
                                    + CastEvents.preCasts(musician) + "/" + CastEvents.casts(musician));
                    // Close and reopen: the cooldown lives in the ledger, not in the session.
                    perf.close();
                    perf.open("zephyrs_wrath");
                })
                .thenIdle(80)
                .thenExecute(() -> h.assertTrue(CastEvents.casts(musician) == 1,
                        "reopening the instrument let the musician cast again inside the cooldown"))
                .thenExecute(() -> GameTestSupport.logout(musician))
                .thenSucceed();
    }

    private static void heatSurge(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-heatsurge", 0, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 3, 0);
        Wolf pet = pet(h, EntityType.WOLF, musician, -3, 0);
        Husk ignored = mob(h, EntityType.HUSK, 0, 3);
        MobEffect rend = effect("irons_spellbooks:rend");
        h.onEachTick(() -> {
            for (LivingEntity spared : List.of(pet, ignored, musician)) {
                h.assertFalse(spared.hasEffect(rend), "Heat Surge rent a protected " + name(spared));
                h.assertFalse(spared.isOnFire(), "Heat Surge set a protected " + name(spared) + " on fire");
            }
        });
        Performance.begin(h, musician, "genshinstrument:ukulele", "mischief_melody");
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(foe.hasEffect(rend), "the hostile was never rent"))
                .thenExecute(() -> GameTestSupport.logout(musician))
                .thenSucceed();
    }

    private static void shockwave(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-shockwave", 0, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 3, 0);
        Wolf pet = pet(h, EntityType.WOLF, musician, -3, 0);
        Husk ignored = mob(h, EntityType.HUSK, 0, 3);
        Creeper creeper = mob(h, EntityType.CREEPER, 0, -4);
        h.onEachTick(() -> {
            h.assertFalse(creeper.isPowered(), "Shockwave charged a creeper (mob transformations are off by default)");
            for (LivingEntity spared : List.of(pet, ignored, musician)) {
                h.assertTrue(spared.getHealth() >= spared.getMaxHealth(), "Shockwave damaged a protected " + name(spared));
            }
        });
        Performance.begin(h, musician, "genshinstrument:glorious_drum", "battle_fanfare");
        h.startSequence()
                .thenWaitUntil(() -> {
                    h.assertTrue(foe.getHealth() < foe.getMaxHealth(), "the hostile was never struck");
                    h.assertTrue(creeper.getHealth() < creeper.getMaxHealth(), "the creeper was never struck");
                })
                .thenExecute(() -> GameTestSupport.logout(musician))
                .thenSucceed();
    }

    private static void earthquake(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-earthquake", 0, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 2.5, 0);
        Wolf pet = pet(h, EntityType.WOLF, musician, -2.5, 0);
        Husk ignored = mob(h, EntityType.HUSK, 0, 2.5);
        MobEffect slow = MobEffects.MOVEMENT_SLOWDOWN;
        h.onEachTick(() -> {
            for (LivingEntity spared : List.of(pet, ignored, musician)) {
                h.assertFalse(spared.hasEffect(slow), "Earthquake slowed a protected " + name(spared));
                h.assertTrue(spared.getHealth() >= spared.getMaxHealth(), "Earthquake damaged a protected " + name(spared));
            }
        });
        Performance perf = Performance.begin(h, musician, "genshinstrument:djem_djem_drum", "earth_tremor");
        Entity[] ordinary = new Entity[1];
        h.startSequence()
                .thenWaitUntil(() -> h.assertFalse(entities(h, "irons_spellbooks:earthquake_aoe", true).isEmpty(),
                        "the cast left no EI-owned earthquake field"))
                .thenWaitUntil(() -> h.assertTrue(foe.hasEffect(slow) || foe.getHealth() < foe.getMaxHealth(),
                        "the field never reached the hostile"))
                .thenExecute(() -> {
                    h.assertTrue(entities(h, "irons_spellbooks:earthquake_aoe", false).isEmpty(),
                            "the cast produced an earthquake field without EI provenance");
                    // An ordinary Iron's field owned by the same player must survive EI's cleanup.
                    ordinary[0] = ordinaryHealingField(h, musician, 6, 6);
                    perf.close();
                })
                .thenWaitUntil(() -> h.assertTrue(entities(h, "irons_spellbooks:earthquake_aoe", true).isEmpty(),
                        "closing the instrument left the EI field behind"))
                .thenExecute(() -> {
                    h.assertTrue(ordinary[0].isAlive(), "EI's cleanup removed an ordinary Iron's entity");
                    ordinary[0].discard();
                    GameTestSupport.logout(musician);
                })
                .thenSucceed();
    }

    private static void poisonSplash(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-poison", 0, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 1.5, 0);
        Wolf pet = pet(h, EntityType.WOLF, musician, -1.5, 0);
        Husk ignored = mob(h, EntityType.HUSK, 0, 1.5);
        MobEffect poison = MobEffects.POISON;
        Wolf[] entrantPet = new Wolf[1];
        Vindicator[] entrantFoe = new Vindicator[1];
        h.onEachTick(() -> {
            for (LivingEntity spared : List.of(pet, ignored, musician)) {
                h.assertFalse(spared.hasEffect(poison), "the poison reached a protected " + name(spared));
            }
            if (entrantPet[0] != null) {
                h.assertFalse(entrantPet[0].hasEffect(poison), "the cloud poisoned an own pet that walked in later");
            }
        });
        Performance.begin(h, musician, "genshinstrument:vintage_lyre", "echoes_of_decay");
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(foe.hasEffect(poison), "the splash never poisoned the hostile"))
                .thenWaitUntil(() -> h.assertFalse(entities(h, "irons_spellbooks:poison_cloud", true).isEmpty(),
                        "the splash left no EI-owned poison cloud"))
                .thenExecute(() -> {
                    h.assertTrue(entities(h, "irons_spellbooks:poison_cloud", false).isEmpty(),
                            "the delayed cloud escaped EI provenance");
                    // Later entrants: the cloud keeps applying EI's policy on its own ticks.
                    Vec3 at = relative(h, entities(h, "irons_spellbooks:poison_cloud", true).get(0).position());
                    entrantPet[0] = GameTestSupport.track(h.spawnWithNoFreeWill(EntityType.WOLF, at));
                    entrantPet[0].tame(musician);
                    entrantFoe[0] = GameTestSupport.track(h.spawnWithNoFreeWill(EntityType.VINDICATOR, at.add(0.5, 0, 0)));
                })
                .thenWaitUntil(() -> h.assertTrue(entrantFoe[0].hasEffect(poison), "the cloud never poisoned a hostile entrant"))
                .thenIdle(20)
                .thenExecute(() -> GameTestSupport.logout(musician))
                .thenWaitUntil(() -> {
                    h.assertTrue(entities(h, "irons_spellbooks:poison_cloud", true).isEmpty(), "logout left an EI poison cloud");
                    h.assertTrue(entities(h, "irons_spellbooks:poison_splash", true).isEmpty(), "logout left an EI poison splash");
                })
                .thenSucceed();
    }

    // --- Support spells ---

    private static void healingCircle(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-healing", 0, 0);
        Wolf pet = pet(h, EntityType.WOLF, musician, -2, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 2, 0);
        Cat ignored = pet(h, EntityType.CAT, musician, 0, 2);
        pet.setHealth(6f);
        foe.setHealth(10f);
        ignored.setHealth(4f);
        h.onEachTick(() -> {
            h.assertTrue(foe.getHealth() <= 10f, "Healing Circle healed a hostile");
            h.assertTrue(ignored.getHealth() <= 4f, "Healing Circle healed an entity in the ignore tag");
        });
        Performance.begin(h, musician, WINDSONG, "zephyrs_blessing");
        h.startSequence()
                .thenWaitUntil(() -> h.assertFalse(entities(h, "irons_spellbooks:healing_aoe", true).isEmpty(),
                        "the cast left no EI-owned healing field"))
                .thenWaitUntil(() -> h.assertTrue(pet.getHealth() > 6f, "the musician's wolf was never healed"))
                .thenExecute(() -> GameTestSupport.logout(musician))
                .thenSucceed();
    }

    private static void fortify(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-fortify", 0, 0);
        Wolf pet = pet(h, EntityType.WOLF, musician, -2, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 2, 0);
        Cat ignored = pet(h, EntityType.CAT, musician, 0, 2);
        MobEffect fortify = effect("irons_spellbooks:fortify");
        h.onEachTick(() -> {
            h.assertFalse(foe.hasEffect(fortify), "Fortify shielded a hostile");
            h.assertFalse(ignored.hasEffect(fortify), "Fortify shielded an entity in the ignore tag");
        });
        Performance.begin(h, musician, "genshinstrument:floral_zither", "bloom_veil");
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(pet.hasEffect(fortify), "the musician's wolf was never fortified"))
                .thenExecute(() -> GameTestSupport.logout(musician))
                .thenSucceed();
    }

    private static void cleanse(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-cleanse", 0, 0);
        Wolf pet = pet(h, EntityType.WOLF, musician, -1.5, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 1.5, 0);
        Cat ignored = pet(h, EntityType.CAT, musician, 0, 1.5);
        for (LivingEntity e : List.<LivingEntity>of(pet, foe, ignored)) {
            e.addEffect(new MobEffectInstance(MobEffects.POISON, 2400));
        }
        h.onEachTick(() -> {
            h.assertTrue(foe.hasEffect(MobEffects.POISON), "Cleanse purged a hostile");
            h.assertTrue(ignored.hasEffect(MobEffects.POISON), "Cleanse purged an entity in the ignore tag");
        });
        Performance.begin(h, musician, "genshinstrument:nightwind_horn", "moonlit_passage");
        h.startSequence()
                .thenWaitUntil(() -> h.assertFalse(pet.hasEffect(MobEffects.POISON), "the musician's wolf was never cleansed"))
                .thenExecute(() -> GameTestSupport.logout(musician))
                .thenSucceed();
    }

    // --- Players, NPCs, coexistence, persistence ---

    /** Frostwave next to another player: PvP decides, not the category toggle (which allows players by default). */
    private static void pvp(GameTestHelper h, boolean allowed) {
        MinecraftServer server = h.getLevel().getServer();
        boolean before = server.isPvpAllowed();
        server.setPvpAllowed(allowed);
        ServerPlayer musician = player(h, "ei-pvp-musician", 0, 0);
        ServerPlayer bystander = player(h, "ei-pvp-bystander", 3, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 0, 3);
        MobEffect chilled = effect("irons_spellbooks:chilled");
        if (!allowed) {
            h.onEachTick(() -> h.assertFalse(bystander.hasEffect(chilled), "Frostwave chilled another player with PvP off"));
        }
        Performance.begin(h, musician, WINDSONG, "zephyrs_wrath");
        h.startSequence()
                .thenWaitUntil(() -> {
                    h.assertTrue(foe.hasEffect(chilled), "the hostile was never chilled");
                    if (allowed) h.assertTrue(bystander.hasEffect(chilled), "with PvP on the other player was spared");
                })
                .thenExecute(() -> {
                    server.setPvpAllowed(before);
                    GameTestSupport.logout(musician);
                    GameTestSupport.logout(bystander);
                })
                .thenSucceed();
    }

    /**
     * An Iron's summon playing an instrument: the NPC path (EI's own cast event,
     * MOB cast source, owner-aware targeting) through the same scheduler and provider.
     */
    private static void summonPerformer(GameTestHelper h) {
        ServerPlayer owner = player(h, "ei-summoner", -5, 0);
        ServerLevel level = h.getLevel();
        // Created from the registry (the class links GeckoLib); owned the way setSummoner does it.
        Mob summon = (Mob) entityType("irons_spellbooks:summoned_zombie").create(level);
        h.assertTrue(summon != null, "summoned_zombie could not be created");
        SummonManager.setOwner(summon, owner);
        Vec3 at = h.absoluteVec(GameTestSupport.CENTER);
        summon.moveTo(at.x, at.y, at.z, 0f, 0f);
        summon.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        summon.setItemInHand(InteractionHand.MAIN_HAND,
                new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation(WINDSONG))));
        level.addFreshEntity(GameTestSupport.track(summon));
        summon.removeFreeWill();
        // No hostile in range: an NPC performer in combat is vetoed by design.
        Wolf pet = pet(h, EntityType.WOLF, owner, -2, 0);
        Cat ignored = pet(h, EntityType.CAT, owner, 2, 0);
        pet.setHealth(6f);
        ignored.setHealth(4f);
        IAuraPerformer performer = PerformerRegistry.wrap(summon, PerformerTier.STATIONARY).orElse(null);
        h.assertTrue(performer != null, "an owned Iron's summon is not wrapped as a performer");
        long start = h.getTick();
        h.onEachTick(() -> {
            if (!summon.isRemoved() && (h.getTick() - start) % Performance.NOTE_EVERY_TICKS == 0) {
                StationaryInstrumentNoteService.processNote(performer, summon.getMainHandItem());
            }
            GameTestSupport.drainPackets();
            h.assertTrue(ignored.getHealth() <= 4f, "the summon's Healing Circle healed an entity in the ignore tag");
            h.assertTrue(CastEvents.preCasts(summon) == 0, "an NPC cast posted Iron's player-only SpellPreCastEvent");
        });
        h.startSequence()
                .thenWaitUntil(() -> {
                    if (entities(h, "irons_spellbooks:healing_aoe", true).isEmpty()) {
                        h.fail("the summon's cast left no EI-owned healing field; " + session(h, summon, performer));
                    }
                })
                .thenWaitUntil(() -> h.assertTrue(pet.getHealth() > 6f, "the summon never healed its owner's wolf"))
                .thenExecute(() -> {
                    h.assertTrue(CastEvents.npcCasts(summon) >= 1, "no PerformanceSpellCastEvent for the NPC cast");
                    summon.discard();
                })
                .thenWaitUntil(() -> h.assertTrue(entities(h, "irons_spellbooks:healing_aoe", true).isEmpty(),
                        "removing the summon left its EI field behind"))
                .thenExecute(() -> GameTestSupport.logout(owner))
                .thenSucceed();
    }

    /** An ordinary Iron's cast beside an active EI field keeps its own targeting: EI scope must not leak. */
    private static void nativeCoexistence(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-native", 0, 0);
        Wolf pet = pet(h, EntityType.WOLF, musician, -2, 0);
        Husk ignored = mob(h, EntityType.HUSK, 0, 2);
        Vindicator caster = mob(h, EntityType.VINDICATOR, 2, 0);
        MobEffect chilled = effect("irons_spellbooks:chilled");
        Performance.begin(h, musician, WINDSONG, "zephyrs_blessing");
        h.startSequence()
                .thenWaitUntil(() -> h.assertFalse(entities(h, "irons_spellbooks:healing_aoe", true).isEmpty(),
                        "no EI field to cast beside"))
                .thenExecute(() -> {
                    int before = CastEvents.preCasts(musician);
                    SpellRegistry.getSpell(new ResourceLocation("irons_spellbooks", "frostwave"))
                            .onCast(h.getLevel(), 1, caster, CastSource.MOB, new MagicData(true));
                    h.assertTrue(pet.hasEffect(chilled), "a native Frostwave skipped the musician's wolf: EI policy leaked");
                    h.assertTrue(ignored.hasEffect(chilled), "a native Frostwave honored EI's ignore tag");
                    h.assertTrue(musician.hasEffect(chilled), "a native Frostwave skipped the musician");
                    h.assertTrue(CastEvents.preCasts(musician) == before, "a native cast was counted as a performance");
                    GameTestSupport.logout(musician);
                })
                .thenSucceed();
    }

    /**
     * Saved EI-owned entities are discarded when their chunk loads again; ordinary ones
     * load normally. {@code addLegacyChunkEntities} posts the same
     * {@code EntityJoinLevelEvent(loadedFromDisk=true)} as the real chunk-load path.
     */
    private static void orphanReload(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-orphan", 0, 0);
        ServerLevel level = h.getLevel();
        Performance.begin(h, musician, WINDSONG, "zephyrs_blessing");
        h.startSequence()
                .thenWaitUntil(() -> h.assertFalse(entities(h, "irons_spellbooks:healing_aoe", true).isEmpty(),
                        "no EI field to unload"))
                .thenExecute(() -> {
                    Entity field = entities(h, "irons_spellbooks:healing_aoe", true).get(0);
                    UUID fieldId = field.getUUID();
                    Entity restored = saveAndReload(h, field);
                    h.assertTrue(restored != null && GameTestSupport.eiOwned(restored), "the saved field lost its EI provenance");
                    level.addLegacyChunkEntities(Stream.of(restored));
                    h.assertTrue(level.getEntity(fieldId) == null, "an EI-owned field resumed from disk");

                    Entity ordinary = ordinaryHealingField(h, musician, -6, -6);
                    UUID ordinaryId = ordinary.getUUID();
                    Entity reloaded = saveAndReload(h, ordinary);
                    h.assertTrue(reloaded != null, "the ordinary field did not save");
                    level.addLegacyChunkEntities(Stream.of(reloaded));
                    Entity back = level.getEntity(ordinaryId);
                    h.assertTrue(back != null, "an ordinary Iron's field was refused on reload");
                    back.discard();
                    GameTestSupport.logout(musician);
                })
                .thenSucceed();
    }

    // --- Helpers ---

    /** Save {@code entity} as its chunk would, remove it, and rebuild it from the saved tag. */
    private static Entity saveAndReload(GameTestHelper h, Entity entity) {
        CompoundTag saved = new CompoundTag();
        h.assertTrue(entity.save(saved), "entity " + entity + " refused to save");
        entity.discard();
        return EntityType.loadEntityRecursive(saved, h.getLevel(), e -> e);
    }

    /** An ordinary (non-EI) Iron's healing field owned by {@code owner}, at CENTER + (dx, dz). */
    private static Entity ordinaryHealingField(GameTestHelper h, ServerPlayer owner, double dx, double dz) {
        Entity field = entityType("irons_spellbooks:healing_aoe").create(h.getLevel());
        h.assertTrue(field instanceof Projectile, "healing_aoe is not a projectile entity");
        ((Projectile) field).setOwner(owner);
        Vec3 at = h.absoluteVec(GameTestSupport.CENTER.add(dx, 0, dz));
        field.moveTo(at.x, at.y, at.z, 0f, 0f);
        h.getLevel().addFreshEntity(GameTestSupport.track(field));
        h.assertFalse(GameTestSupport.eiOwned(field), "an ordinary field picked up EI provenance");
        return field;
    }

    /** The scheduler's own view of a performer, for failure messages. */
    private static String session(GameTestHelper h, LivingEntity entity, IAuraPerformer performer) {
        String combat = entity instanceof Mob mob
                ? " target=" + mob.getTarget() + " aggressive=" + mob.isAggressive() : "";
        return "alive=" + entity.isAlive() + " removed=" + entity.isRemoved() + " at=" + entity.blockPosition()
                + " lastHurtByMob=" + entity.getLastHurtByMob() + combat + " health=" + entity.getHealth()
                + " canPerform=" + performer.canPerformNow(h.getLevel()) + " owner=" + performer.ownerUuid().orElse(null)
                + " instrument=" + performer.instrumentStack() + " session="
                + String.join(" | ", PerformanceSpellScheduler.describe(entity.getUUID(), h.getLevel().getServer()));
    }

    private static Vec3 relative(GameTestHelper h, Vec3 absolute) {
        return absolute.subtract(h.absoluteVec(Vec3.ZERO));
    }

    private static String name(LivingEntity e) {
        return e.getType().getDescriptionId() + " " + e.getName().getString();
    }

    /** Offhand stationary instrument casts native Iron's spell cleanly without requiring mainhand. */
    private static void offhandSpellCast(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-offhand-spell", 0, 0);
        ResourceLocation lyreId = new ResourceLocation(WINDSONG);
        Item lyreItem = ForgeRegistries.ITEMS.getValue(lyreId);
        h.assertTrue(lyreItem != null && lyreItem != Items.AIR, "missing windsong_lyre");
        ItemStack offhand = new ItemStack(lyreItem);
        musician.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        musician.setItemInHand(InteractionHand.OFF_HAND, offhand);

        Vindicator foe = mob(h, EntityType.VINDICATOR, 3, 0);
        MobEffect chilled = effect("irons_spellbooks:chilled");
        AuraManager.onInstrumentOpen(musician, new InstrumentSession(
                lyreId, InteractionHand.OFF_HAND, null, musician.level().dimension()));
        AuraManager.selectStationary(musician, lyreId, AuraSelections.Choice.explicit("zephyrs_wrath"));

        long start = h.getTick();
        h.onEachTick(() -> {
            if ((h.getTick() - start) % Performance.NOTE_EVERY_TICKS == 0) {
                StationaryInstrumentNoteService.processPlayedNote(
                        musician, lyreId, InteractionHand.OFF_HAND, null, StationaryInstrumentNoteService.NotePhase.TAP);
            }
            GameTestSupport.drainPackets();
        });
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(CastEvents.casts(musician) >= 1 && foe.hasEffect(chilled),
                        "offhand instrument did not cast frostwave"))
                .thenExecute(() -> {
                    AuraManager.onInstrumentClose(musician);
                    GameTestSupport.logout(musician);
                })
                .thenSucceed();
    }

    /** Placed EMI koto casts native Iron's spell cleanly even though Performer.instrumentStack() is empty. */
    private static void placedKotoSpellCast(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-placed-spell", 0, 0);
        ResourceLocation kotoId = new ResourceLocation("evenmoreinstruments", "koto");
        Block kotoBlock = ForgeRegistries.BLOCKS.getValue(kotoId);
        h.assertTrue(kotoBlock != null && kotoBlock != Blocks.AIR, "koto block missing");
        BlockPos kotoPos = musician.blockPosition().offset(1, 0, 0);
        h.getLevel().setBlock(kotoPos, kotoBlock.defaultBlockState(), 3);

        Vindicator foe = mob(h, EntityType.VINDICATOR, 3, 0);
        MobEffect chilled = effect("irons_spellbooks:chilled");
        musician.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        AuraManager.onInstrumentOpen(musician, new InstrumentSession(
                kotoId, null, kotoPos, musician.level().dimension()));
        AuraManager.SelectResult sel = AuraManager.selectStationary(
                musician, kotoId, AuraSelections.Choice.explicit("fathomless_pull"));
        h.assertTrue(sel == AuraManager.SelectResult.ACCEPTED, "koto selection was " + sel);

        long start = h.getTick();
        h.onEachTick(() -> {
            if ((h.getTick() - start) % Performance.NOTE_EVERY_TICKS == 0) {
                StationaryInstrumentNoteService.processPlayedNote(
                        musician, kotoId, null, kotoPos, StationaryInstrumentNoteService.NotePhase.TAP);
            }
            GameTestSupport.drainPackets();
        });
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(CastEvents.casts(musician) >= 1 && foe.hasEffect(chilled),
                        "placed koto did not cast frostwave; " + session(h, musician,
                                new PlayerPerformer(musician, PerformerTier.STATIONARY))))
                .thenExecute(() -> {
                    h.getLevel().setBlock(kotoPos, Blocks.AIR.defaultBlockState(), 3);
                    AuraManager.onInstrumentClose(musician);
                    GameTestSupport.logout(musician);
                })
                .thenSucceed();
    }

    /** Canceling Iron's SpellPreCastEvent must prevent SpellOnCastEvent without falling back to legacy potions. */
    private static void preCastCancelBlocked(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-precancel", 0, 0);
        CastEvents.CANCEL_PRE.add(musician.getUUID());
        Performance perf = Performance.begin(h, musician, WINDSONG, "zephyrs_blessing");
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(CastEvents.preCasts(musician) >= 1, "SpellPreCastEvent did not fire"))
                .thenExecuteAfter(25, () -> {
                    h.assertTrue(CastEvents.casts(musician) == 0, "cancelled SpellPreCastEvent still cast spell");
                    h.assertFalse(musician.hasEffect(MobEffects.REGENERATION),
                            "cancelled native cast must not fall back to legacy Regeneration");
                    CastEvents.CANCEL_PRE.remove(musician.getUUID());
                    perf.close();
                    GameTestSupport.logout(musician);
                })
                .thenSucceed();
    }

    /** MANA_AND_INSTRUMENT mode blocks casts with 0 mana and deducts mana once available. */
    private static void manaAndInstrumentMode(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-manamode", 0, 0);
        EIServerConfig.IRONS_RESOURCE_MODE.set(SpellResourceMode.MANA_AND_INSTRUMENT);
        MagicData magic = MagicData.getPlayerMagicData(musician);
        boolean[] allowMana = {false};
        magic.setMana(0f);
        h.onEachTick(() -> {
            if (!allowMana[0]) magic.setMana(0f);
        });

        Performance perf = Performance.begin(h, musician, WINDSONG, "zephyrs_blessing");
        h.startSequence()
                .thenExecuteAfter(40, () -> {
                    h.assertTrue(CastEvents.casts(musician) == 0,
                            "MANA_AND_INSTRUMENT must block cast at 0 mana");
                    allowMana[0] = true;
                    magic.setMana(1000f);
                })
                .thenWaitUntil(() -> h.assertTrue(CastEvents.casts(musician) >= 1 && magic.getMana() < 1000f,
                        "MANA_AND_INSTRUMENT must cast and consume mana once available"))
                .thenExecute(() -> {
                    EIServerConfig.IRONS_RESOURCE_MODE.set(SpellResourceMode.INSTRUMENT);
                    perf.close();
                    GameTestSupport.logout(musician);
                })
                .thenSucceed();
    }

    /** Directly verify IronsSpellbooksOwnerProvider on summoned_zombie. */
    private static void summonOwnerProvider(GameTestHelper h) {
        ServerPlayer owner = player(h, "ei-ownerprov", 0, 0);
        Mob summon = (Mob) entityType("irons_spellbooks:summoned_zombie").create(h.getLevel());
        h.assertTrue(summon != null, "summoned_zombie missing");
        SummonManager.setOwner(summon, owner);
        h.getLevel().addFreshEntity(GameTestSupport.track(summon));

        IronsSpellbooksOwnerProvider provider = new IronsSpellbooksOwnerProvider();
        h.assertTrue(provider.appliesTo(summon), "provider must apply to summoned_zombie");
        h.assertTrue(provider.ownerOf(summon).map(id -> id.equals(owner.getUUID())).orElse(false),
                "provider must return summoner UUID");
        summon.discard();
        GameTestSupport.logout(owner);
        h.succeed();
    }

    /**
     * 1.8.0 Iron's Spells + Melodic Invocation:
     * Partial notes never start warmup or cast; pattern completion enters native warmup (no
     * instant free cast on the matching tick), commits once after warmup, consumes PER_INVOCATION
     * latch, and repeating the pattern during cooldown never double-casts or resets debt.
     */
    private static void melodicPatternSpellWarmupAndCooldown(GameTestHelper h) {
        ServerPlayer musician = player(h, "ei-melodic-spell", 0, 0);
        Vindicator foe = mob(h, EntityType.VINDICATOR, 3, 0);
        MobEffect chilled = effect("irons_spellbooks:chilled");
        ResourceLocation lyreId = new ResourceLocation(WINDSONG);
        Item lyreItem = ForgeRegistries.ITEMS.getValue(lyreId);
        h.assertTrue(lyreItem != null && lyreItem != Items.AIR, "missing windsong_lyre");
        musician.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(lyreItem));

        Runnable cleanup = () -> {
            AuraManager.onInstrumentClose(musician);
            try {
                com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                        com.crims.effectiveinstruments.aura.BuffTier.STATIONARY, WINDSONG, null, "cleanup");
            } catch (java.io.IOException ignored) {}
            com.crims.effectiveinstruments.aura.AuraRegistry.rebuild(
                    com.crims.effectiveinstruments.aura.AuraRegistry.ChangeReason.RELOAD);
            GameTestSupport.logout(musician);
        };

        try {
            com.google.gson.JsonObject row = new com.google.gson.JsonObject();
            row.addProperty("default", "zephyrs_blessing");
            com.google.gson.JsonArray allowed = new com.google.gson.JsonArray();
            allowed.add("zephyrs_blessing");
            allowed.add("zephyrs_wrath");
            row.add("allowed", allowed);
            row.addProperty("activationPolicy", "SELECTED_PATTERN");
            row.addProperty("latchScope", "PER_INVOCATION");
            com.google.gson.JsonObject pats = new com.google.gson.JsonObject();
            com.google.gson.JsonArray bSeq = new com.google.gson.JsonArray();
            bSeq.add("L2"); bSeq.add("M4"); bSeq.add("H6");
            pats.add("zephyrs_blessing", bSeq);
            com.google.gson.JsonArray seq = new com.google.gson.JsonArray();
            seq.add("L1"); seq.add("M3"); seq.add("H5");
            pats.add("zephyrs_wrath", seq);
            row.add("patterns", pats);
            com.crims.effectiveinstruments.data.WorldMappingOverrides.put(
                    com.crims.effectiveinstruments.aura.BuffTier.STATIONARY, WINDSONG, row, "gametest");
            com.crims.effectiveinstruments.aura.AuraRegistry.rebuild(
                    com.crims.effectiveinstruments.aura.AuraRegistry.ChangeReason.RELOAD);
            var resolved = com.crims.effectiveinstruments.aura.AuraRegistry.resolvedPatterns(
                    com.crims.effectiveinstruments.aura.BuffTier.STATIONARY, lyreId);
            h.assertTrue(resolved.policy() == com.crims.effectiveinstruments.melody.ActivationPolicy.SELECTED_PATTERN
                            && resolved.latchScope() == com.crims.effectiveinstruments.melody.PatternLatchScope.PER_INVOCATION,
                    "SELECTED_PATTERN + PER_INVOCATION override did not apply");
        } catch (RuntimeException | Error | java.io.IOException e) {
            cleanup.run();
            throw new AssertionError(e);
        }

        AuraManager.onInstrumentOpen(musician, new InstrumentSession(
                lyreId, InteractionHand.MAIN_HAND, null, musician.level().dimension()));
        AuraManager.selectStationary(musician, lyreId, AuraSelections.Choice.explicit("zephyrs_wrath"));

        // Sustain incomplete note "L1" for 35 ticks (>20t warmup): LEGACY_ACTIVITY would cast here,
        // whereas SELECTED_PATTERN must keep preCasts == 0 and casts == 0.
        boolean[] sustainNotes = {true};
        long[] suppressTick = {-1L};
        long start = h.getTick();
        h.onEachTick(() -> {
            if (sustainNotes[0] && h.getTick() != suppressTick[0]
                    && (h.getTick() - start) % Performance.NOTE_EVERY_TICKS == 0) {
                StationaryInstrumentNoteService.processPlayedNote(musician, lyreId, InteractionHand.MAIN_HAND, null,
                        StationaryInstrumentNoteService.NotePhase.TAP,
                        com.crims.effectiveinstruments.melody.NoteIdentityCapability.NOTE_IDENTITY_VERIFIED, "L1");
            }
            GameTestSupport.drainPackets();
            h.assertTrue(CastEvents.casts(musician) <= 1, "repeated pattern bypassed native spell cooldown");
        });

        h.startSequence()
                .thenExecuteAfter(35, () -> {
                    sustainNotes[0] = false;
                    if (CastEvents.preCasts(musician) != 0 || CastEvents.casts(musician) != 0) {
                        cleanup.run();
                        h.fail("incomplete notes started warmup or cast a spell");
                    }
                })
                .thenExecuteAfter(1, () -> StationaryInstrumentNoteService.processPlayedNote(
                        musician, lyreId, InteractionHand.MAIN_HAND, null,
                        StationaryInstrumentNoteService.NotePhase.TAP,
                        com.crims.effectiveinstruments.melody.NoteIdentityCapability.NOTE_IDENTITY_VERIFIED, "L1"))
                .thenExecuteAfter(1, () -> StationaryInstrumentNoteService.processPlayedNote(
                        musician, lyreId, InteractionHand.MAIN_HAND, null,
                        StationaryInstrumentNoteService.NotePhase.TAP,
                        com.crims.effectiveinstruments.melody.NoteIdentityCapability.NOTE_IDENTITY_VERIFIED, "M3"))
                .thenExecuteAfter(1, () -> {
                    // Complete H5: enters warmup, MUST NOT cast instantaneously on the matching note!
                    StationaryInstrumentNoteService.processPlayedNote(musician, lyreId, InteractionHand.MAIN_HAND, null,
                            StationaryInstrumentNoteService.NotePhase.TAP,
                            com.crims.effectiveinstruments.melody.NoteIdentityCapability.NOTE_IDENTITY_VERIFIED, "H5");
                    if (CastEvents.casts(musician) != 0) {
                        cleanup.run();
                        h.fail("pattern completion must enter scheduler warmup, never cast instantaneously");
                    }
                    suppressTick[0] = h.getTick();
                    sustainNotes[0] = true;
                })
                .thenWaitUntil(() -> h.assertTrue(CastEvents.casts(musician) == 1 && foe.hasEffect(chilled),
                        "pattern-authorized warmup never committed Frostwave"))
                .thenExecute(() -> {
                    sustainNotes[0] = false;
                    // PER_INVOCATION latch must have cleared active authorization after the single commit!
                    AuraManager.PlayerAuraState st = AuraManager.getState(musician.getUUID());
                    if (st == null || st.getActiveAuraId() != null) {
                        cleanup.run();
                        h.fail("PER_INVOCATION latch must expire authorization after one committed spell");
                    }
                })
                // Replay full pattern L1 -> M3 -> H5 across distinct ticks inside cooldown: must not double-cast!
                .thenExecuteAfter(1, () -> StationaryInstrumentNoteService.processPlayedNote(
                        musician, lyreId, InteractionHand.MAIN_HAND, null,
                        StationaryInstrumentNoteService.NotePhase.TAP,
                        com.crims.effectiveinstruments.melody.NoteIdentityCapability.NOTE_IDENTITY_VERIFIED, "L1"))
                .thenExecuteAfter(1, () -> StationaryInstrumentNoteService.processPlayedNote(
                        musician, lyreId, InteractionHand.MAIN_HAND, null,
                        StationaryInstrumentNoteService.NotePhase.TAP,
                        com.crims.effectiveinstruments.melody.NoteIdentityCapability.NOTE_IDENTITY_VERIFIED, "M3"))
                .thenExecuteAfter(1, () -> {
                    StationaryInstrumentNoteService.processPlayedNote(
                            musician, lyreId, InteractionHand.MAIN_HAND, null,
                            StationaryInstrumentNoteService.NotePhase.TAP,
                            com.crims.effectiveinstruments.melody.NoteIdentityCapability.NOTE_IDENTITY_VERIFIED, "H5");
                    suppressTick[0] = h.getTick();
                    sustainNotes[0] = true;
                })
                .thenIdle(50)
                .thenExecute(() -> {
                    sustainNotes[0] = false;
                    boolean ok = CastEvents.casts(musician) == 1;
                    cleanup.run();
                    h.assertTrue(ok, "re-matching pattern inside spell cooldown cast a second spell");
                })
                .thenSucceed();
    }

    /** Counts cast events per caster: Iron's player events and EI's NPC event. */
    public static final class CastEvents {
        private static final Map<UUID, Integer> PRE = new ConcurrentHashMap<>();
        private static final Map<UUID, Integer> ON = new ConcurrentHashMap<>();
        private static final Map<UUID, Integer> NPC = new ConcurrentHashMap<>();
        private static final Set<UUID> CANCEL_PRE = ConcurrentHashMap.newKeySet();

        @SubscribeEvent
        public static void onPreCast(SpellPreCastEvent event) {
            PRE.merge(event.getEntity().getUUID(), 1, Integer::sum);
            if (CANCEL_PRE.contains(event.getEntity().getUUID())) {
                event.setCanceled(true);
            }
        }

        @SubscribeEvent
        public static void onSpellCast(SpellOnCastEvent event) {
            ON.merge(event.getEntity().getUUID(), 1, Integer::sum);
        }

        @SubscribeEvent
        public static void onPerformanceCast(PerformanceSpellCastEvent event) {
            NPC.merge(event.getEntity().getUUID(), 1, Integer::sum);
        }

        static int preCasts(Entity e) {
            return PRE.getOrDefault(e.getUUID(), 0);
        }

        static int casts(Entity e) {
            return ON.getOrDefault(e.getUUID(), 0);
        }

        static int npcCasts(Entity e) {
            return NPC.getOrDefault(e.getUUID(), 0);
        }

        private CastEvents() {}
    }

    private IronsSpellGameTests() {}
}
