package dev.turboism.adapter.cubism.warpalt;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.event.MouseEvent;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Keeps the pressed side of each selected pair in charge of a native point drag. */
final class NativeWarpPointGesture {
    private static final String CPOINT_CLASS = "com.live2d.type.CPoint";
    private static final int VERTICAL_MOTION = 1;
    private static final int HORIZONTAL_MOTION = 2;
    private static final ThreadLocal<Gesture> CURRENT = new ThreadLocal<>();

    private record Pair(int driver, float driverX, float driverY, float counterpartX, float counterpartY) {}

    static final class Gesture {
        static final int CALLER_UNKNOWN = 0;
        static final int CALLER_ALLOWED = 1;
        static final int CALLER_DENIED = 2;

        final float x;
        final float y;
        final WeakReference<Object> view;
        final Map<float[], int[]> drivers = new IdentityHashMap<>();
        final Map<float[], Map<Integer, Integer>> overflowDrivers = new IdentityHashMap<>();
        final Map<float[], Map<Integer, Pair>> warpPairs = new IdentityHashMap<>();
        final Map<float[], BitSet> written = new IdentityHashMap<>();
        int tickCallerState;

        Gesture(Object view, float x, float y) {
            this.view = new WeakReference<>(view);
            this.x = x;
            this.y = y;
        }

        void resetTickCallerState() {
            tickCallerState = CALLER_UNKNOWN;
        }

        void resetTick() {
            tickCallerState = CALLER_UNKNOWN;
            if (!written.isEmpty()) {
                for (BitSet bits : written.values()) {
                    bits.clear();
                }
            }
        }

        int driver(float[] positions, int index, int other, float px, float py, float ox, float oy) {
            int key = Math.min(index, other);
            int capacity = positions.length >> 1;
            if (key >= 0 && key < capacity) {
                int[] table = drivers.get(positions);
                if (table == null) {
                    table = new int[capacity];
                    drivers.put(positions, table);
                }
                int cached = table[key];
                if (cached != 0) return cached - 1;
                int chosen = chooseDriver(index, other, key, px, py, ox, oy);
                table[key] = chosen + 1;
                return chosen;
            }
            Map<Integer, Integer> pairDrivers = overflowDrivers.computeIfAbsent(positions, ignored -> new HashMap<>());
            Integer cached = pairDrivers.get(key);
            if (cached != null) return cached;
            int chosen = chooseDriver(index, other, key, px, py, ox, oy);
            pairDrivers.put(key, chosen);
            return chosen;
        }

        private int chooseDriver(int index, int other, int key, float px, float py, float ox, float oy) {
            double adx = px - x;
            double ady = py - y;
            double a = adx * adx + ady * ady;
            double bdx = ox - x;
            double bdy = oy - y;
            double b = bdx * bdx + bdy * bdy;
            return a < b ? index : b < a ? other : key;
        }
    }

    private NativeWarpPointGesture() {}

    static void clear() {
        CURRENT.remove();
    }

    static Gesture currentGesture() {
        return CURRENT.get();
    }

    static void resetTickCallerState() {
        Gesture gesture = CURRENT.get();
        if (gesture != null) {
            gesture.resetTickCallerState();
        }
    }

    static void input(Object view, Object pack, boolean enabled) {
        if (!enabled) {
            clear();
            return;
        }
        try {
            if (!(NativeMirrorInput.awt(pack) instanceof MouseEvent mouse)) return;
            if (mouse.getID() == MouseEvent.MOUSE_PRESSED) {
                clear();
                if (mouse.getButton() != MouseEvent.BUTTON1) return;
                InputHandles handles = INPUT_HANDLES.get(view.getClass());
                Object point = handles.pointCtor.invokeExact(mouse.getX(), mouse.getY());
                Object camera = handles.getCameraManager.invokeExact(view);
                Object document = handles.componentToDocument.invokeExact(camera, point);
                float docX = (float) handles.vecX.invokeExact(document);
                float docY = (float) handles.vecY.invokeExact(document);
                CURRENT.set(new Gesture(view, docX, docY));
            } else if (mouse.getID() == MouseEvent.MOUSE_RELEASED) {
                clear();
            } else {
                Gesture gesture = CURRENT.get();
                if (gesture != null) {
                    if (gesture.view.get() != view) clear();
                    else gesture.resetTick();
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            clear();
        }
    }

    /** Returns whether the native body must skip an already mirrored or deferred counterpart. */
    static boolean move(Object ref, Object target, float weight, int axis) throws ReflectiveOperationException {
        return move(CURRENT.get(), ref, target, weight, axis);
    }

    /** Returns whether the native body must skip an already mirrored or deferred counterpart. */
    static boolean move(Gesture gesture, Object ref, Object target, float weight, int axis)
            throws ReflectiveOperationException {
        if (gesture == null || ref == null || target == null || axis == 0 || !Float.isFinite(weight) || weight <= 0)
            return false;
        float[] positions = NativeWarpAltReflectionOps.warpMovePositions(ref);
        int index = NativeWarpAltReflectionOps.warpMoveIndex(ref);
        Object source = NativeWarpAltReflectionOps.warpMoveSource(ref);
        int width = NativeWarpAltReflectionOps.warpSourceCol(source) + 1;
        int height = NativeWarpAltReflectionOps.warpSourceRow(source) + 1;
        if (width < 1 || height < 1 || positions.length != 2L * width * height || index < 0 || index >= width * height)
            return false;
        int other = axis == VERTICAL_MOTION
                ? (height - 1 - index / width) * width + index % width
                : index / width * width + width - 1 - index % width;
        if (other == index) return false;
        BitSet written = gesture.written.computeIfAbsent(positions, ignored -> new BitSet());
        if (written.get(index)) return true;
        Map<Integer, Pair> pairs = gesture.warpPairs.computeIfAbsent(positions, ignored -> new HashMap<>());
        int key = Math.min(index, other);
        Pair pair = pairs.get(key);
        if (pair == null) {
            Object view = gesture.view.get();
            Object counterpart = NativeWarpAltMirrorBridge.counterpartForGesture(ref, other);
            if (view == null || counterpart == null) return false;
            Object editMode = NativeWarpAltReflectionOps.viewCurrentEditMode(view);
            if (editMode == null) return false;
            Object model = NativeWarpAltReflectionOps.editModeCurrentModel(editMode);
            if (model == null) return false;
            Object a = NativeWarpAltReflectionOps.warpPosOnCanvas(ref, model);
            Object b = NativeWarpAltReflectionOps.warpPosOnCanvas(counterpart, model);
            int driver = gesture.chooseDriver(
                    index,
                    other,
                    key,
                    NativeWarpAltReflectionOps.vectorX(a),
                    NativeWarpAltReflectionOps.vectorY(a),
                    NativeWarpAltReflectionOps.vectorX(b),
                    NativeWarpAltReflectionOps.vectorY(b));
            int partner = driver == index ? other : index;
            pair = new Pair(
                    driver,
                    positions[driver * 2],
                    positions[driver * 2 + 1],
                    positions[partner * 2],
                    positions[partner * 2 + 1]);
            pairs.put(key, pair);
        }
        if (pair.driver() != index) return true;
        float nextX = positions[index * 2] * (1 - weight) + NativeWarpAltReflectionOps.vectorX(target) * weight;
        float nextY = positions[index * 2 + 1] * (1 - weight) + NativeWarpAltReflectionOps.vectorY(target) * weight;
        if (!Float.isFinite(nextX) || !Float.isFinite(nextY)) return false;
        // Gesture baselines preserve the initial shape and prevent cumulative rounding drift.
        double dx = (double) nextX - pair.driverX();
        double dy = (double) nextY - pair.driverY();
        positions[other * 2] = (float) (pair.counterpartX() + (axis == HORIZONTAL_MOTION ? -dx : dx));
        positions[other * 2 + 1] = (float) (pair.counterpartY() + (axis == VERTICAL_MOTION ? -dy : dy));
        written.set(index);
        written.set(other);
        return false;
    }

    private static final ReflectCaches.PerClassCache<InputHandles> INPUT_HANDLES = ReflectCaches.perClass(viewType -> {
        try {
            return new InputHandles(viewType);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    });

    private static final class InputHandles {
        final MethodHandle pointCtor;
        final MethodHandle getCameraManager;
        final MethodHandle componentToDocument;
        final MethodHandle vecX;
        final MethodHandle vecY;

        InputHandles(Class<?> viewType) throws ReflectiveOperationException {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            Class<?> componentPoint = HostClassCache.load(viewType.getClassLoader(), CPOINT_CLASS, false);
            Constructor<?> cPointCtor = HostHandleBinder.publicConstructor(componentPoint, int.class, int.class);
            HostHandleBinder.open(cPointCtor);
            pointCtor = lookup.unreflectConstructor(cPointCtor)
                    .asType(MethodType.methodType(Object.class, int.class, int.class));

            Method camMethod = HostHandleBinder.publicMethod(viewType, hostSymbol("viewContext.getCameraManager"));
            HostHandleBinder.open(camMethod);
            Class<?> cameraType = camMethod.getReturnType();
            getCameraManager = lookup.unreflect(camMethod).asType(MethodType.methodType(Object.class, Object.class));

            Method toDocMethod = HostHandleBinder.publicMethod(
                    cameraType, hostSymbol("cameraManager.componentToDocument"), componentPoint);
            HostHandleBinder.open(toDocMethod);
            Class<?> vecType = toDocMethod.getReturnType();
            componentToDocument = lookup.unreflect(toDocMethod)
                    .asType(MethodType.methodType(Object.class, Object.class, Object.class));

            Method xMethod = HostHandleBinder.publicMethod(vecType, hostSymbol("gVector2.getX"));
            Method yMethod = HostHandleBinder.publicMethod(vecType, hostSymbol("gVector2.getY"));
            HostHandleBinder.open(xMethod);
            HostHandleBinder.open(yMethod);
            vecX = lookup.unreflect(xMethod).asType(MethodType.methodType(float.class, Object.class));
            vecY = lookup.unreflect(yMethod).asType(MethodType.methodType(float.class, Object.class));
        }
    }
}
