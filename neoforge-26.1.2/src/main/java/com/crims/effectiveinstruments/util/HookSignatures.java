package com.crims.effectiveinstruments.util;

import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Pre-transformation verification for EI's optional compatibility hooks. A mixin
 * plugin reads each target class's <em>untransformed</em> bytecode and checks that
 * every method and call site the hooks inject at exists with the pinned signature
 * — so an unsupported or changed release is detected (and the hooks skipped)
 * before any class is transformed, instead of failing at injection time or, worse,
 * silently matching nothing.
 *
 * <p>Holds no target-mod names itself; callers pass mod ids and internal class names.
 */
public final class HookSignatures {

    /** A call that must appear inside the target method (any of {@code names}). */
    public record Call(String owner, Set<String> names, String desc) {}

    /**
     * One required target.
     *
     * @param owner   internal name of the target class
     * @param names   acceptable method names (dev and production names for vanilla overrides)
     * @param desc    method descriptor
     * @param call    call site that must be present inside the method, or {@code null}
     */
    public record Requirement(String owner, Set<String> names, String desc, @Nullable Call call) {
        public static Requirement method(String owner, String name, String desc) {
            return new Requirement(owner, Set.of(name), desc, null);
        }

        public static Requirement callIn(String owner, String name, String desc, Call call) {
            return new Requirement(owner, Set.of(name), desc, call);
        }
    }

    /**
     * Verify every requirement. {@code loader} returns the untransformed class node for
     * an internal name, or {@code null} if it cannot be read. Returns the first
     * failure, or empty when all requirements hold.
     */
    public static Optional<String> verify(List<Requirement> requirements, Function<String, ClassNode> loader) {
        for (Requirement r : requirements) {
            ClassNode node;
            try {
                node = loader.apply(r.owner());
            } catch (Throwable t) {
                return Optional.of(r.owner() + ": unreadable (" + t + ")");
            }
            if (node == null) return Optional.of(r.owner() + ": class not found");
            MethodNode method = null;
            for (MethodNode m : node.methods) {
                if (r.names().contains(m.name) && r.desc().equals(m.desc)) {
                    method = m;
                    break;
                }
            }
            if (method == null) return Optional.of(r.owner() + "." + r.names() + r.desc() + ": method missing");
            if (r.call() != null && !containsCall(method, r.call())) {
                return Optional.of(r.owner() + "." + method.name + ": call " + r.call().owner() + "."
                        + r.call().names() + r.call().desc() + " missing");
            }
        }
        return Optional.empty();
    }

    /**
     * Loader over the raw class files in a mod's own jar. This is the untransformed
     * view: under ModLauncher the mixin bytecode provider refuses
     * {@code runTransformers=false}, and a transformed read from inside a config
     * plugin would run other transformers on the target before mixin is ready.
     * Returns {@code null} when the mod or the class file is absent.
     */
    public static Function<String, ClassNode> modFileReader(String modId) {
        return internalName -> {
            var loader = net.neoforged.fml.loading.FMLLoader.getCurrentOrNull();
            LoadingModList mods = loader == null ? null : loader.getLoadingModList();
            ModFileInfo info = mods == null ? null : mods.getModFileById(modId);
            if (info == null) return null;
            var contents = info.getFile().getContents();
            String resource = internalName + ".class";
            if (!contents.containsFile(resource)) return null;
            byte[] bytes;
            try {
                bytes = contents.readFile(resource);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
            return node;
        };
    }

    private static boolean containsCall(MethodNode method, Call call) {
        if (method.instructions == null) return false;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode m && m.owner.equals(call.owner())
                    && call.names().contains(m.name) && m.desc.equals(call.desc())) {
                return true;
            }
        }
        return false;
    }

    private HookSignatures() {}
}
