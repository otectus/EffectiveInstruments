package com.crims.effectiveinstruments.gametest;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Shared GameTest plumbing: the arena, survival mock players, mobs and EI-owned entity lookups. */
final class GameTestSupport {

    /** 17x6x17 smooth-stone floor (src/gametest/resources). */
    static final Identifier ARENA = Identifier.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "gametest/arena");
    /**
     * Arena centre, standing on the floor. Relative coordinates count from the
     * structure block, and the template's layer 0 (the floor) sits at relative y=1.
     */
    static final Vec3 CENTER = new Vec3(8.5, 2, 8.5);
    /** Persistent-data key EI writes on every native entity its casts own (IronsFieldRegistry.TAG). */
    static final String EI_OWNED = "effectiveinstruments_spell_field";

    private static final Map<UUID, ServerPlayer> PLAYERS = new LinkedHashMap<>();
    private static final Map<UUID, EmbeddedChannel> CHANNELS = new LinkedHashMap<>();
    /** Entities tests created; earlier arenas stay in the world, and their mobs would be targets. */
    private static final List<Entity> SPAWNED = new ArrayList<>();

    record TestSpec(String group, String name, int timeoutTicks, Consumer<GameTestHelper> body) {}

    private static final java.lang.reflect.Field ENTITY_MANAGER_FIELD = resolveEntityManagerField();

    private static java.lang.reflect.Field resolveEntityManagerField() {
        for (java.lang.reflect.Field f : ServerLevel.class.getDeclaredFields()) {
            if (net.minecraft.world.level.entity.PersistentEntitySectionManager.class.isAssignableFrom(f.getType())) {
                f.setAccessible(true);
                return f;
            }
        }
        throw new IllegalStateException("ServerLevel entityManager field not found");
    }

    private static boolean isArenaEntityTicking(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        return level.isPositionEntityTicking(helper.absolutePos(new BlockPos(0, 2, 0)))
                && level.isPositionEntityTicking(helper.absolutePos(new BlockPos(16, 2, 0)))
                && level.isPositionEntityTicking(helper.absolutePos(new BlockPos(0, 2, 16)))
                && level.isPositionEntityTicking(helper.absolutePos(new BlockPos(16, 2, 16)));
    }

    /**
     * Ensure every chunk overlapping the 17x17 arena has completed async EntityStorage
     * promotion to ENTITY_TICKING before spawning non-player mobs or querying ServerLevel#getEntity(UUID).
     */
    static void ensureArenaEntityTicking(GameTestHelper helper) {
        if (isArenaEntityTicking(helper)) return;
        ServerLevel level = helper.getLevel();
        net.minecraft.world.level.entity.PersistentEntitySectionManager<?> entityManager;
        try {
            entityManager = (net.minecraft.world.level.entity.PersistentEntitySectionManager<?>) ENTITY_MANAGER_FIELD.get(level);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Failed to read ServerLevel entityManager", e);
        }
        long deadlineNanos = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (!isArenaEntityTicking(helper)) {
            if (System.nanoTime() >= deadlineNanos) {
                throw new IllegalStateException("Arena chunks failed to reach entity-ticking readiness within 5s at "
                        + helper.absolutePos(BlockPos.ZERO));
            }
            boolean didWork = level.getChunkSource().pollTask();
            level.getChunkSource().tick(() -> true, false);
            entityManager.tick();
            if (!didWork && !isArenaEntityTicking(helper)) {
                try {
                    Thread.sleep(2L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    /**
     * One test per environment: environments run cleanly isolated so one test's
     * entities and effects never reach into another test's arena.
     */
    static TestSpec test(String group, String name, int timeoutTicks, Consumer<GameTestHelper> body) {
        Consumer<GameTestHelper> wrapped = helper -> {
            // Whatever an earlier (possibly failed) test left behind goes now.
            logoutAll();
            SPAWNED.forEach(Entity::discard);
            SPAWNED.clear();
            com.crims.effectiveinstruments.aura.EffectLedger.clear();
            ensureArenaEntityTicking(helper);
            body.accept(helper);
        };
        return new TestSpec(group, name, timeoutTicks, wrapped);
    }

    /**
     * A survival player logged in through the real {@code PlayerList.placeNewPlayer}
     * path (login events, capabilities, EI's catalog sync). Unlike vanilla's mock
     * player it is not creative (creative players are invulnerable and skip
     * cooldowns), and its connection sits on an in-memory channel because Forge's
     * login hooks need one.
     */
    static ServerPlayer player(GameTestHelper helper, String name, double dx, double dz) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        GameProfile profile = new GameProfile(UUID.randomUUID(), name);
        ServerPlayer player = new ServerPlayer(server, level, profile, ClientInformation.createDefault()) {};
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        CommonListenerCookie cookie = new CommonListenerCookie(
                profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        Vec3 at = helper.absoluteVec(CENTER.add(dx, 0, dz));
        player.teleportTo(level, at.x, at.y, at.z, java.util.Set.of(), 0f, 0f, false);
        PLAYERS.put(player.getUUID(), player);
        CHANNELS.put(player.getUUID(), channel);
        return player;
    }

    /** Drop the packets queued for mock players; nothing reads them. */
    static void drainPackets() {
        for (EmbeddedChannel channel : CHANNELS.values()) channel.releaseOutbound();
    }

    /** The real logout path: PlayerLoggedOutEvent, EI's logout cleanup, player-list removal. */
    static void logout(ServerPlayer player) {
        if (PLAYERS.remove(player.getUUID()) == null) return;
        player.connection.onDisconnect(new DisconnectionDetails(Component.literal("GameTest finished")));
        EmbeddedChannel channel = CHANNELS.remove(player.getUUID());
        if (channel != null) {
            channel.releaseOutbound();
            channel.close();
        }
    }

    static void logoutAll() {
        for (ServerPlayer player : List.copyOf(PLAYERS.values())) logout(player);
    }

    /** A mob without goals at {@code CENTER + (dx, 0, dz)}; it keeps physics and status-effect ticking. */
    static <T extends Mob> T mob(GameTestHelper helper, EntityType<T> type, double dx, double dz) {
        return track(helper.spawnWithNoFreeWill(type, CENTER.add(dx, 0, dz)));
    }

    /** Register an entity a test created so the next test starts without it. */
    static <T extends Entity> T track(T entity) {
        SPAWNED.add(entity);
        return entity;
    }

    static <T extends TamableAnimal> T pet(GameTestHelper helper, EntityType<T> type, ServerPlayer owner,
                                          double dx, double dz) {
        T pet = mob(helper, type, dx, dz);
        pet.tame(owner);
        return pet;
    }

    static Holder<MobEffect> effect(String id) {
        return BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(id))
                .orElseThrow(() -> new IllegalStateException("mob effect " + id + " is not registered"));
    }

    static EntityType<?> entityType(String id) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(id)).orElse(null);
        if (type == null) throw new IllegalStateException("entity type " + id + " is not registered");
        return type;
    }

    /** Arena bounds with headroom (relative rotation is always NONE here). */
    static AABB arena(GameTestHelper helper) {
        return new AABB(
                Vec3.atLowerCornerOf(helper.absolutePos(BlockPos.ZERO)),
                Vec3.atLowerCornerOf(helper.absolutePos(new BlockPos(17, 8, 17)))
        ).inflate(4);
    }

    static boolean eiOwned(Entity entity) {
        return entity.getPersistentData().contains(EI_OWNED);
    }

    /** Living (not removed) entities of {@code typeId} in the arena, EI-owned or not as requested. */
    static List<Entity> entities(GameTestHelper helper, String typeId, boolean owned) {
        EntityType<?> type = entityType(typeId);
        return helper.getLevel().getEntities((Entity) null, arena(helper),
                e -> e.getType() == type && !e.isRemoved() && eiOwned(e) == owned);
    }

    /** Execute each step on its own consecutive server tick, running {@code cleanup} on finish or failure. */
    static void runTickSteps(GameTestHelper helper, Runnable cleanup, Runnable... steps) {
        var seq = helper.startSequence();
        for (Runnable step : steps) {
            seq = seq.thenExecuteAfter(1, () -> {
                try {
                    step.run();
                } catch (RuntimeException | Error err) {
                    cleanup.run();
                    throw err;
                }
            });
        }
        seq.thenExecute(cleanup).thenSucceed();
    }

    private GameTestSupport() {}
}
