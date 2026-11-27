package com.fnfmod.client.anim;

import com.fnfmod.FnfMod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Captures animated BBS model-bone transforms while BBS renders a performer. */
public final class BbsPartTransformCapture {
    private static final Map<UUID, Map<String, Matrix4f>> TRANSFORMS = new ConcurrentHashMap<>();
    private static final ThreadLocal<Capture> CURRENT = new ThreadLocal<>();
    private static volatile Field bonesField;
    private static volatile Method entrySetMethod;
    private static volatile Field contextStackField;
    private static volatile boolean warned;

    private record Capture(UUID player, Map<String, Matrix4f> transforms) {}

    private BbsPartTransformCapture() {}

    /** Begins a fresh transform snapshot for the BBS form render of this player. */
    public static void begin(Player player) {
        if (player == null) return;
        TRANSFORMS.remove(player.getUUID());
        CURRENT.set(new Capture(player.getUUID(), new HashMap<>()));
    }

    /** Called just after BBS captures the current model bones and before it clears that cache. */
    public static void capture(Object renderer, Object context) {
        Capture capture = CURRENT.get();
        if (capture == null || renderer == null || context == null) return;
        try {
            Object cache = bones(renderer);
            Object entries = entrySet(cache);
            Matrix4f root = poseMatrix(context);
            if (cache == null || entries == null || root == null) return;
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            root.m30(root.m30() + (float) camera.x);
            root.m31(root.m31() + (float) camera.y);
            root.m32(root.m32() + (float) camera.z);
            capture.transforms().put("", new Matrix4f(root));
            for (Object item : (Iterable<?>) entries) {
                if (!(item instanceof Map.Entry<?, ?> entry) || !(entry.getKey() instanceof String name)) continue;
                Object value = entry.getValue();
                if (value == null) continue;
                Method matrixMethod = value.getClass().getMethod("matrix");
                Object rawMatrix = matrixMethod.invoke(value);
                if (rawMatrix instanceof Matrix4f bone) {
                    capture.transforms().put(name, new Matrix4f(root).mul(bone));
                }
            }
        } catch (Throwable error) {
            warnOnce(error);
        }
    }

    /** Publishes the complete snapshot after BBS finishes rendering the performer. */
    public static void end(Player player) {
        Capture capture = CURRENT.get();
        if (capture == null) return;
        CURRENT.remove();
        if (player != null && player.getUUID().equals(capture.player())
                && !capture.transforms().isEmpty()) {
            TRANSFORMS.put(capture.player(), Map.copyOf(capture.transforms()));
        }
    }

    public static Matrix4f transform(Player player, String part) {
        if (player == null || part == null) return null;
        Map<String, Matrix4f> parts = TRANSFORMS.get(player.getUUID());
        Matrix4f matrix = parts == null ? null : parts.get(part);
        return matrix == null ? null : new Matrix4f(matrix);
    }

    public static void clear() {
        TRANSFORMS.clear();
        CURRENT.remove();
    }

    private static Object bones(Object renderer) throws ReflectiveOperationException {
        Field field = bonesField;
        if (field == null || !field.getDeclaringClass().isInstance(renderer)) {
            field = findField(renderer.getClass(), "bones");
            field.setAccessible(true);
            bonesField = field;
        }
        return field.get(renderer);
    }

    private static Object entrySet(Object cache) throws ReflectiveOperationException {
        if (cache == null) return null;
        Method method = entrySetMethod;
        if (method == null || !method.getDeclaringClass().isInstance(cache)) {
            method = cache.getClass().getMethod("entrySet");
            entrySetMethod = method;
        }
        return method.invoke(cache);
    }

    private static Matrix4f poseMatrix(Object context) throws ReflectiveOperationException {
        Field field = contextStackField;
        if (field == null || !field.getDeclaringClass().isInstance(context)) {
            field = findField(context.getClass(), "stack");
            field.setAccessible(true);
            contextStackField = field;
        }
        Object stack = field.get(context);
        Object pose = invokeNoArgs(stack, "last", "method_23760");
        Object matrix = invokeNoArgs(pose, "pose", "method_23761");
        return matrix instanceof Matrix4f value ? new Matrix4f(value) : null;
    }

    private static Object invokeNoArgs(Object target, String... names) throws ReflectiveOperationException {
        if (target == null) return null;
        for (String name : names) {
            try { return target.getClass().getMethod(name).invoke(target); }
            catch (NoSuchMethodException ignored) {}
        }
        throw new NoSuchMethodException(target.getClass().getName());
    }

    private static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try { return current.getDeclaredField(name); }
            catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(type.getName() + "#" + name);
    }

    private static void warnOnce(Throwable error) {
        if (warned) return;
        warned = true;
        FnfMod.LOGGER.warn("Could not capture BBS animation part transforms for Lua parenting", error);
    }
}
