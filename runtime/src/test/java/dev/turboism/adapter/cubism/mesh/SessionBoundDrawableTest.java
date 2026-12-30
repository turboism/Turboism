package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.mesh.MeshTool;
import dev.turboism.sdk.cubism.mesh.MeshToolContext;
import dev.turboism.sdk.cubism.mesh.SelectionMode;
import dev.turboism.sdk.cubism.mesh.VertexSelection;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class SessionBoundDrawableTest {

    @Test
    void explicitlyImplementsEveryDeclaredDrawableMethodWithoutDynamicProxy() {
        final Set<String> drawableMethods = Arrays.stream(Drawable.class.getDeclaredMethods())
                .filter(m -> !Modifier.isStatic(m.getModifiers()) && Modifier.isPublic(m.getModifiers()))
                .map(SessionBoundDrawableTest::methodKey)
                .collect(Collectors.toSet());
        final Set<String> delegateMethods = Arrays.stream(
                        SessionBoundMeshEditor.SessionBoundDrawable.class.getDeclaredMethods())
                .filter(m -> !Modifier.isStatic(m.getModifiers()) && Modifier.isPublic(m.getModifiers()))
                .map(SessionBoundDrawableTest::methodKey)
                .collect(Collectors.toSet());

        assertFalse(drawableMethods.isEmpty());
        assertEquals(drawableMethods, delegateMethods);
    }

    @Test
    void reusesSingleStaticDelegatePerLeaseAndForwardsEveryMethodWithExactPermissionOperationName() throws Exception {
        final List<String> checkedPermissions = new ArrayList<>();
        final List<String> forwardedCalls = new ArrayList<>();
        final Drawable recordingTarget = recordingDrawable(forwardedCalls);
        final MutableSession session = new MutableSession(1L, recordingTarget);
        final MeshToolCoordinator coordinator = new MeshToolCoordinator();
        coordinator.register(
                "plugin",
                1,
                noopTool(),
                (permission, operation) -> {
                    assertEquals(PermissionIds.TURBOISM_CUBISM_MODEL_READ, permission);
                    checkedPermissions.add(operation);
                },
                false);
        coordinator.beginSession(session);
        coordinator.activate("plugin", 1, "tool");

        final SessionBoundMeshEditor editor =
                new SessionBoundMeshEditor(coordinator.activeLease().orElseThrow(), (permission, operation) -> {
                    assertEquals(PermissionIds.TURBOISM_CUBISM_MODEL_READ, permission);
                    checkedPermissions.add(operation);
                });

        final Drawable first = editor.mesh();
        final Drawable second = editor.mesh();
        assertSame(first, second);
        assertFalse(Proxy.isProxyClass(first.getClass()));
        assertEquals(List.of("mesh.mesh", "mesh.mesh"), checkedPermissions);

        checkedPermissions.clear();
        for (final Method method : Drawable.class.getDeclaredMethods()) {
            if (Modifier.isStatic(method.getModifiers()) || !Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            method.invoke(first, defaultArguments(method.getParameterTypes()));
            final String expectedOp = "mesh.drawable." + method.getName();
            assertEquals(expectedOp, checkedPermissions.get(checkedPermissions.size() - 1));
            assertEquals(methodKey(method), forwardedCalls.get(forwardedCalls.size() - 1));
        }
    }

    @Test
    void failsClosedWhenLeaseRevokedDrawableUnavailableOrPermissionDenied() {
        final MutableSession session = new MutableSession(7L, minimalDrawable("mesh-a"));
        final MeshToolCoordinator coordinator = new MeshToolCoordinator();
        final boolean[] allowRead = {true};
        coordinator.register("plugin", 1, noopTool(), (permission, operation) -> {}, false);
        coordinator.beginSession(session);
        coordinator.activate("plugin", 1, "tool");

        final SessionBoundMeshEditor editor =
                new SessionBoundMeshEditor(coordinator.activeLease().orElseThrow(), (permission, operation) -> {
                    if (!allowRead[0]) {
                        throw new CubismPermissionException("denied: " + permission + " " + operation);
                    }
                });

        final Drawable bound = editor.mesh();
        assertEquals(new ArtMeshId("mesh-a"), bound.id());

        // Switching target drawable in the same session is observed dynamically without recreating delegate.
        session.drawable = minimalDrawable("mesh-b");
        assertEquals(new ArtMeshId("mesh-b"), bound.id());

        // Unavailable drawable fails closed.
        session.drawable = null;
        assertThrows(IllegalStateException.class, bound::id);
        assertThrows(IllegalStateException.class, editor::mesh);

        // Permission denial fails closed.
        session.drawable = minimalDrawable("mesh-c");
        allowRead[0] = false;
        assertThrows(CubismPermissionException.class, bound::id);
        allowRead[0] = true;
        assertEquals(new ArtMeshId("mesh-c"), bound.id());

        // Expired lease fails closed.
        coordinator.replaceHostGeneration(8L);
        assertThrows(IllegalStateException.class, bound::id);
        assertThrows(IllegalStateException.class, editor::mesh);
        assertTrue(true);
    }

    private static String methodKey(final Method method) {
        return method.getName()
                + Arrays.stream(method.getParameterTypes())
                        .map(Class::getName)
                        .collect(Collectors.joining(",", "(", ")"));
    }

    private static Object[] defaultArguments(final Class<?>[] parameterTypes) {
        final Object[] args = new Object[parameterTypes.length];
        for (int i = 0; i < parameterTypes.length; i++) {
            final Class<?> type = parameterTypes[i];
            if (type == boolean.class) {
                args[i] = Boolean.FALSE;
            } else if (type == byte.class) {
                args[i] = (byte) 0;
            } else if (type == short.class) {
                args[i] = (short) 0;
            } else if (type == int.class) {
                args[i] = 0;
            } else if (type == long.class) {
                args[i] = 0L;
            } else if (type == float.class) {
                args[i] = 0f;
            } else if (type == double.class) {
                args[i] = 0d;
            } else if (type == char.class) {
                args[i] = '\0';
            } else {
                args[i] = null;
            }
        }
        return args;
    }

    private static Drawable recordingDrawable(final List<String> calls) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                    calls.add(methodKey(method));
                    final Class<?> returnType = method.getReturnType();
                    if (returnType == boolean.class) {
                        return Boolean.FALSE;
                    }
                    if (returnType == byte.class) {
                        return (byte) 0;
                    }
                    if (returnType == int.class) {
                        return 0;
                    }
                    if (returnType == float.class) {
                        return 0f;
                    }
                    return null;
                });
    }

    private static Drawable minimalDrawable(final String id) {
        return new Drawable() {
            @Override
            public ArtMeshId id() {
                return new ArtMeshId(id);
            }

            @Override
            public byte constantFlag() {
                return 0;
            }

            @Override
            public byte dynamicFlag() {
                return 0;
            }

            @Override
            public BlendMode blendMode() {
                return BlendMode.NORMAL;
            }

            @Override
            public int textureIndex() {
                return 0;
            }

            @Override
            public int drawOrder() {
                return 0;
            }

            @Override
            public int renderOrder() {
                return 0;
            }

            @Override
            public float getOpacity() {
                return 1f;
            }

            @Override
            public IntSequence masks() {
                return EMPTY_INTS;
            }

            @Override
            public FloatSequence vertexPositions() {
                return EMPTY_FLOATS;
            }

            @Override
            public FloatSequence vertexUvs() {
                return EMPTY_FLOATS;
            }

            @Override
            public IntSequence indices() {
                return EMPTY_INTS;
            }

            @Override
            public Color multiplyColor() {
                return new Color(1f, 1f, 1f, 1f);
            }

            @Override
            public Color screenColor() {
                return new Color(0f, 0f, 0f, 1f);
            }

            @Override
            public int parentPartIndex() {
                return -1;
            }

            @Override
            public int parentDeformerIndex() {
                return -1;
            }

            @Override
            public IntSequence parameters() {
                return EMPTY_INTS;
            }
        };
    }

    private static final IntSequence EMPTY_INTS = new IntSequence() {
        @Override
        public int size() {
            return 0;
        }

        @Override
        public int get(final int index) {
            throw new IndexOutOfBoundsException(index);
        }
    };

    private static final FloatSequence EMPTY_FLOATS = new FloatSequence() {
        @Override
        public int size() {
            return 0;
        }

        @Override
        public float get(final int index) {
            throw new IndexOutOfBoundsException(index);
        }
    };

    private static MeshTool noopTool() {
        return new MeshTool() {
            @Override
            public String id() {
                return "tool";
            }

            @Override
            public String label() {
                return "Tool";
            }

            @Override
            public String iconResourcePath() {
                return "icons/tool.png";
            }

            @Override
            public void activate(final MeshToolContext context) {}

            @Override
            public void deactivate() {}
        };
    }

    private static final class MutableSession implements MeshToolCoordinator.Session {
        private final long generation;
        private Drawable drawable;

        MutableSession(final long generation, final Drawable drawable) {
            this.generation = generation;
            this.drawable = drawable;
        }

        @Override
        public long hostGeneration() {
            return generation;
        }

        @Override
        public boolean revalidate() {
            return true;
        }

        @Override
        public Drawable drawable() {
            return drawable;
        }

        @Override
        public VertexSelection selection() {
            return VertexSelection.empty();
        }

        @Override
        public void select(final VertexSelection selection, final SelectionMode mode) {}
    }
}
