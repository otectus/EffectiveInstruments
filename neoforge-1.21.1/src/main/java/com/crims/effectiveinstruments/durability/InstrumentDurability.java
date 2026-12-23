package com.crims.effectiveinstruments.durability;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.config.InstrumentDurabilityConfig;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * NBT-backed durability for foreign instrument items. The mod does not own any
 * instrument items (they come from Genshin Instruments, Even More Instruments,
 * and Immersive Melodies), so we can't set {@code maxDamage} on the
 * {@link net.minecraft.world.item.Item} class. Instead we track a single int
 * under the tag key {@value #TAG_KEY} on the stack, initialised lazily on first
 * access.
 *
 * <p>When the durability value is missing from the stack's NBT, the helper
 * treats the instrument as full (max). That means existing instruments in
 * 1.3.x worlds "just work" when a 1.4.0 install is loaded — the first hover or
 * first play call triggers initialisation.
 */
public final class InstrumentDurability {
    /**
     * Stack-NBT key for the current durability value. Prefixed to avoid collisions
     * with vanilla and other mods. Value type: int.
     */
    public static final String TAG_KEY = "EIDurability";

    /**
     * Per-Item cached tracking result. Registry lookups are hot — `getCurrent`
     * and `getMax` are called on every item-slot render frame for every tracked
     * stack, plus the durability-bar decorator calls `isTracked` on every item
     * render pass. Caching avoids a `BuiltInRegistries.ITEM.getKey()` per frame.
     * Invalidated via {@link #invalidateEntryCache} when the durability config
     * reloads.
     */
    private static final java.util.Map<net.minecraft.world.item.Item, InstrumentDurabilityConfig.Entry> ENTRY_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** Sentinel for "item known to have no entry"; placing it in the cache avoids repeat misses. */
    private static final InstrumentDurabilityConfig.Entry NO_ENTRY =
            new InstrumentDurabilityConfig.Entry(-1, null, 0);

    /**
     * 1.7.0: items eligible for the default maximum without an explicit durability
     * row — instruments in a published stationary/mobile mapping (server: the
     * registry; remote client: the synced set). Addon instruments can also be
     * tagged {@code effectiveinstruments:instruments} (or the documented
     * {@code effective_instruments:instruments}). A whole backend namespace is no
     * longer eligible: accessories such as Even More Instruments' violin bow, bachi,
     * records and looper never wear.
     */
    private static volatile Set<ResourceLocation> mappedInstruments = Set.of();
    /** Remote-client wear switch and default max from the server, or {@code null} on a server. */
    @Nullable
    private static volatile Boolean clientEnabled = null;
    private static volatile int clientDefaultMax = 0;

    public static final net.minecraft.tags.TagKey<Item> INSTRUMENTS_TAG = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(com.crims.effectiveinstruments.EffectiveInstrumentsMod.MODID, "instruments"));
    public static final net.minecraft.tags.TagKey<Item> INSTRUMENTS_TAG_ALIAS = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.ITEM, ResourceLocation.fromNamespaceAndPath("effective_instruments", "instruments"));

    /** Server: publish the mapped instrument set (registry rebuild). */
    public static void publishMappedInstruments(Set<ResourceLocation> ids) {
        mappedInstruments = Set.copyOf(ids);
        invalidateEntryCache();
    }

    /** Remote client: adopt the server's instrument set and wear policy. */
    public static void acceptClientInstruments(Set<ResourceLocation> ids, boolean enabled, int defaultMax) {
        mappedInstruments = Set.copyOf(ids);
        clientEnabled = ids.isEmpty() && defaultMax == 0 ? null : enabled;
        clientDefaultMax = defaultMax;
    }

    public static Set<ResourceLocation> mappedInstruments() {
        return mappedInstruments;
    }

    /** True when {@code stack} counts as an instrument (explicit row, mapping, or tag). */
    public static boolean isInstrumentItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return false;
        return InstrumentDurabilityConfig.get(id) != null || mappedInstruments.contains(id)
                || stack.is(INSTRUMENTS_TAG) || stack.is(INSTRUMENTS_TAG_ALIAS);
    }

    /** Whether wear is on (server config, or the server's value on a remote client). */
    public static boolean durabilityEnabled() {
        Boolean c = clientEnabled;
        return c != null ? c : EIServerConfig.isDurabilityEnabledSafe();
    }

    @Nullable
    private static InstrumentDurabilityConfig.Entry resolveEntry(ItemStack stack) {
        if (stack.isEmpty()) return null;
        InstrumentDurabilityConfig.Entry cached = ENTRY_CACHE.get(stack.getItem());
        if (cached != null) return cached == NO_ENTRY ? null : cached;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        InstrumentDurabilityConfig.Entry entry = id == null ? null : InstrumentDurabilityConfig.get(id);
        if (entry == null && id != null && (mappedInstruments.contains(id)
                || stack.is(INSTRUMENTS_TAG) || stack.is(INSTRUMENTS_TAG_ALIAS))) {
            entry = synthesizeDefaultEntry();
        }
        ENTRY_CACHE.put(stack.getItem(), entry == null ? NO_ENTRY : entry);
        return entry;
    }

    /** Default-max entry for an eligible instrument without its own row. */
    @Nullable
    private static InstrumentDurabilityConfig.Entry synthesizeDefaultEntry() {
        int defaultMax = clientEnabled != null ? clientDefaultMax : EIServerConfig.getDurabilityDefaultMaxSafe();
        if (defaultMax <= 0) return null;
        return new InstrumentDurabilityConfig.Entry(defaultMax, null, Math.max(1, defaultMax / 5));
    }

    /** Drop cached entries; call after the durability table or the instrument set changed. */
    public static void invalidateEntryCache() {
        ENTRY_CACHE.clear();
    }

    /**
     * Current durability of a stack. Returns the configured max if the tag is
     * absent and the stack is a known instrument, or {@code 0} if the stack is
     * not a tracked instrument at all.
     */
    public static int getCurrent(ItemStack stack) {
        InstrumentDurabilityConfig.Entry entry = resolveEntry(stack);
        if (entry == null) return 0;

        Integer comp = EIDataComponents.DURABILITY.isBound() ? stack.get(EIDataComponents.DURABILITY.get()) : null;
        if (comp != null) {
            return Math.max(0, Math.min(comp, entry.maxDurability()));
        }
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom != null && custom.contains(TAG_KEY)) {
            int raw = custom.copyTag().getInt(TAG_KEY);
            return Math.max(0, Math.min(raw, entry.maxDurability()));
        }
        return entry.maxDurability();
    }

    /**
     * Configured max durability for the stack's item, or the global
     * {@code DURABILITY_DEFAULT_MAX} when the item isn't in the mapping. Returns
     * {@code 0} for non-item stacks.
     */
    public static int getMax(ItemStack stack) {
        InstrumentDurabilityConfig.Entry entry = resolveEntry(stack);
        return entry == null ? 0 : entry.maxDurability();
    }

    /** True only if the stack is a tracked instrument (has a max durability). */
    public static boolean isTracked(ItemStack stack) {
        return getMax(stack) > 0;
    }

    /** True when durability is at 0 and further play should be gated. */
    public static boolean isBroken(ItemStack stack) {
        if (!durabilityEnabled()) return false;
        if (!isTracked(stack)) return false;
        return getCurrent(stack) <= 0;
    }

    /**
     * Subtract {@code amount} from the stack's durability, clamping to 0. If the
     * value transitions from {@code >0} to {@code ≤0}, plays the vanilla
     * item-break sound and spawns break particles. Caller is responsible for
     * routing the "aura turns off" signal (see
     * {@link com.crims.effectiveinstruments.aura.AuraManager#onInstrumentClose}
     * and the IM handler's {@code onExplicitClear}).
     *
     * @param player nullable — used to position the break sound/particles. When
     *               null, the transition still fires but without visual feedback.
     * @return {@code true} when this call caused the transition to broken.
     */
    public static boolean damage(ItemStack stack, int amount, @Nullable ServerPlayer player) {
        if (!durabilityEnabled()) return false;
        if (amount <= 0) return false;
        if (!isTracked(stack)) return false;
        // Creative immunity: matches vanilla tool behavior by default. Admins
        // and testers can flip `durability.creativeImmunity = false` in
        // server.toml to verify depletion in creative mode.
        if (player != null
                && player.getAbilities().instabuild
                && EIServerConfig.safe(EIServerConfig.DURABILITY_CREATIVE_IMMUNITY, Boolean.TRUE)) {
            return false;
        }

        int before = getCurrent(stack);
        if (before <= 0) return false;

        int after = Math.max(0, before - amount);
        writeValue(stack, after);

        if (after == 0 && before > 0) {
            onBreakTransition(stack, player);
            return true;
        }
        return false;
    }

    /**
     * Restore {@code amount} points to the stack's durability, clamping to max.
     * Returns the new current value. Does nothing when durability is disabled
     * or the item is untracked.
     */
    public static int repair(ItemStack stack, int amount) {
        if (!durabilityEnabled()) return getCurrent(stack);
        if (amount <= 0) return getCurrent(stack);
        if (!isTracked(stack)) return 0;

        int max = getMax(stack);
        int current = getCurrent(stack);
        int next = Math.min(max, current + amount);
        writeValue(stack, next);
        return next;
    }

    /** Set durability directly (used by the admin subcommand). Clamps to [0, max]. */
    public static int set(ItemStack stack, int value) {
        if (!isTracked(stack)) return 0;
        int clamped = Math.max(0, Math.min(value, getMax(stack)));
        writeValue(stack, clamped);
        return clamped;
    }

    private static void writeValue(ItemStack stack, int value) {
        if (EIDataComponents.DURABILITY.isBound()) {
            stack.set(EIDataComponents.DURABILITY.get(), value);
        }
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom != null && custom.contains(TAG_KEY)) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(TAG_KEY));
        }
    }

    private static void onBreakTransition(ItemStack stack, @Nullable ServerPlayer player) {
        if (player == null) return;
        ServerLevel level = player.serverLevel();
        try {
            level.playSound(
                    null,
                    player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ITEM_BREAK, SoundSource.PLAYERS,
                    0.8f, 0.9f + level.random.nextFloat() * 0.2f
            );
            level.sendParticles(
                    new ItemParticleOption(ParticleTypes.ITEM, stack),
                    player.getX(), player.getY() + 1.0, player.getZ(),
                    10, 0.2, 0.2, 0.2, 0.05
            );
        } catch (Exception e) {
            EffectiveInstrumentsMod.LOGGER.debug("Failed to spawn break feedback", e);
        }
    }

    private InstrumentDurability() {}
}
