package dev.turboism.adapter.cubism.optimization.animation;

import dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.OptimizationAnimationHostNames;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Rewrites admitted Cubism animation evaluation and timeline/Graph Editor UI classes across all
 * reviewed builds while failing closed on any unexpected class bytes.
 */
public final class AnimationAccelerationTransformer implements ClassFileTransformer {

    private static final String FAILURE_SOURCE_MISMATCH = "animation acceleration source is not the reviewed artifact";
    private static final String FAILURE_METHOD_ABSENT = "reviewed animation method absent";
    private static final String FAILURE_SHAPE_MISMATCH = "animation method shape mismatch";
    private static final String FAILURE_NOT_APPLIED = "animation acceleration fast path was not applied";
    private static final String FAILURE_LOCATOR_SEPARATOR = " at ";
    private static final String NO_FRAMES_MARKER = "<no frames>";

    private static final String LIST_OWNER = "java/util/List";
    private static final String ARRAY_LIST_OWNER = "java/util/ArrayList";
    private static final String ITERATOR_OWNER = "java/util/Iterator";
    private static final String METHOD_SIZE = "size";
    private static final String METHOD_HAS_NEXT = "hasNext";
    private static final String DESC_INT_VOID = "()I";
    private static final String METHOD_GET_DISPLAY_FRAME = "getDisplayFrame";
    private static final String DESC_GET_DISPLAY_FRAME = "(I)I";
    private static final String MAKE_CONCAT = "makeConcatWithConstants";
    private static final String RECIPE_NEG_ZERO = "-0:\u0001";
    private static final String RECIPE_SEC_SUB = "\u0001:\u0001";
    private static final String RECIPE_FRAME = "\u0001";
    private static final String DESC_STR_TO_STR = "(Ljava/lang/String;)Ljava/lang/String;";
    private static final String DESC_INT_STR_TO_STR = "(ILjava/lang/String;)Ljava/lang/String;";
    private static final String DESC_INT_TO_STR = "(I)Ljava/lang/String;";
    private static final String FIELD_TRACK_CHILDREN = "trackChildren";
    private static final String FIELD_BEZIER_HANDLE_COLOR = "color_BezierHandle";
    private static final String FMT_PAD5 = "%05d";
    private static final String FMT_TIMECODE_NEG = "-%02d:%02d:";
    private static final String METHOD_TIMELINE_FRAME_B = OptimizationAnimationHostNames.METHOD_TIMELINE_FRAME_B;
    private static final String METHOD_TIMELINE_FRAME_C = OptimizationAnimationHostNames.METHOD_TIMELINE_FRAME_C;
    private static final String CORE_TIMELINE_OWNER = OptimizationAnimationHostNames.CORE_TIMELINE_OWNER;
    private static final String GRAPH_POINT_COLOR_PREFIX = "drawCurve$getPointColor";
    private static final String GRAPH_TEXT_COLOR_PREFIX = "drawCurve$getPointTextColor";
    private static final String CONTRACT_ID = "animation-acceleration";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String LOG_INVOKE_METHOD = OptimizationAnimationHostNames.LOG_INVOKE_METHOD;
    private static final int EXPECTED_FORMAT_NEG_SUBFRAME_CALLS = 4;
    private static final int EXPECTED_TOTAL_SITES = 7;

    private final ClassLoader loader;
    private final Path artifact;
    private final AnimationAccelerationTarget target;
    private final Map<String, byte[]> references;
    private final List<String> groupTestImplShape;
    private final List<String> groupForFaShape;
    private final List<String> movieInfoSubframeShape;
    private final List<String> utilsTimecodeShapeBytes;
    private final List<String> headerPaintShape;
    private final List<String> graphPaintShape;
    private final List<String> graphDrawCurveShapeBytes;

    private final boolean movieInfoNegateSubframe;
    private final AnimationMethodEmitters.UtilsTimecodeShape utilsTimecodeShape;
    private final AnimationMethodEmitters.GraphDrawCurveShape graphDrawCurveShape;

    private volatile String failure;
    private volatile int groupMatches;
    private volatile int movieInfoMatches;
    private volatile int utilsMatches;
    private volatile int headerMatches;
    private volatile int graphMatches;
    private volatile int totalSites;

    /**
     * Constructs an animation acceleration transformer validated against reference host class bytes.
     *
     * @param loader permitted host class loader
     * @param artifact normalized path to the admitted host JAR
     * @param references unmodified reference bytecode keyed by internal class name
     * @param target resolved animation target metadata
     */
    public AnimationAccelerationTransformer(
            final ClassLoader loader,
            final Path artifact,
            final Map<String, byte[]> references,
            final AnimationAccelerationTarget target) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.artifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        this.references = Map.copyOf(Objects.requireNonNull(references, "references"));
        this.target = Objects.requireNonNull(target, "target");

        groupTestImplShape = requireShape(
                "groupTrackTestImpl",
                AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER,
                AnimationAccelerationTarget.updateTrackInstanceTestImplMethod(),
                target.updateTrackInstanceTestImplDescriptor());
        groupForFaShape = requireShape(
                "groupTrack",
                AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER,
                AnimationAccelerationTarget.updateTrackInstanceForFaMethod(),
                target.updateTrackInstanceForFaDescriptor());
        movieInfoSubframeShape = requireShape(
                "movieInfoSubframe",
                AnimationAccelerationTarget.MOVIE_INFO_OWNER,
                AnimationAccelerationTarget.getDisplaySubframeMethod(),
                AnimationAccelerationTarget.getDisplaySubframeDescriptor());
        headerPaintShape = requireShape(
                "headerRowEdit",
                AnimationAccelerationTarget.HEADER_PANEL_OWNER,
                AnimationAccelerationTarget.paintExeMethod(),
                AnimationAccelerationTarget.paintExeDescriptor());
        graphPaintShape = requireShape(
                "graphPaint",
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                AnimationAccelerationTarget.paintExeMethod(),
                AnimationAccelerationTarget.paintExeDescriptor());
        graphDrawCurveShapeBytes = requireShape(
                "drawCurve",
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                AnimationAccelerationTarget.drawCurveMethod(),
                AnimationAccelerationTarget.drawCurveDescriptor());

        movieInfoNegateSubframe =
                detectSubframeNegation(requireReference(AnimationAccelerationTarget.MOVIE_INFO_OWNER));
        utilsTimecodeShape = detectUtilsTimecodeShape(requireReference(target.timelineUtilsOwner()), target);
        utilsTimecodeShapeBytes = requireShape(
                "timelineStatusTimecode", target.timelineUtilsOwner(), utilsTimecodeShape.methodName(), "()V");
        graphDrawCurveShape =
                detectGraphDrawCurveShape(requireReference(AnimationAccelerationTarget.GRAPH_EDITOR_OWNER));
    }

    /**
     * Returns the most recent refusal reason recorded during transformation, or {@code null}.
     *
     * @return the failure
     */
    public String failure() {
        return failure;
    }

    /**
     * Returns rewritten match count ({@code 0} or {@code 1}) for one owner class internal name.
     *
     * @param internalName the internal name
     * @return the matches for
     */
    public int matchesFor(final String internalName) {
        if (AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER.equals(internalName)) {
            return groupMatches;
        }
        if (AnimationAccelerationTarget.MOVIE_INFO_OWNER.equals(internalName)) {
            return movieInfoMatches;
        }
        if (target.timelineUtilsOwner().equals(internalName)) {
            return utilsMatches;
        }
        if (AnimationAccelerationTarget.HEADER_PANEL_OWNER.equals(internalName)) {
            return headerMatches;
        }
        if (AnimationAccelerationTarget.GRAPH_EDITOR_OWNER.equals(internalName)) {
            return graphMatches;
        }
        return 0;
    }

    /**
     * Returns expected match count for one owner class internal name.
     *
     * @param internalName the internal name
     * @return the expected matches for
     */
    public int expectedMatchesFor(final String internalName) {
        return target.rewrittenOwners().contains(internalName) ? 1 : 0;
    }

    /**
     * Returns total rewritten method sites across transformed owners.
     *
     * @return the sites
     */
    public int sites() {
        return totalSites;
    }

    /**
     * Returns total expected rewritten method sites for this admitted build.
     *
     * @return the expected total sites
     */
    public int expectedTotalSites() {
        return EXPECTED_TOTAL_SITES;
    }

    /**
     * Derives the rewritten {@code HeaderRowEditPanel.paint_exe} instruction shape from official
     * {@code HeaderRowEditPanel} bytes so downstream transforms can verify composition against an
     * attested baseline.
     *
     * @param reference official classfile bytes of {@link AnimationAccelerationTarget#HEADER_PANEL_OWNER}
     * @return rewritten {@code paint_exe} instruction shape, or {@code null} when the input does not match
     */
    public static List<String> composedHeaderPaintShape(final byte[] reference) {
        return deriveComposedShape(
                reference,
                "headerRowEdit",
                AnimationAccelerationTarget.HEADER_PANEL_OWNER,
                AnimationAccelerationTarget.paintExeMethod(),
                AnimationAccelerationTarget.paintExeDescriptor(),
                HeaderRowEditMethodVisitor::new);
    }

    /**
     * Derives the rewritten {@code GraphEditor.paint_exe} instruction shape from official
     * {@code GraphEditor} bytes so downstream transforms can verify composition against an
     * attested baseline.
     *
     * @param reference official classfile bytes of {@link AnimationAccelerationTarget#GRAPH_EDITOR_OWNER}
     * @return rewritten {@code paint_exe} instruction shape, or {@code null} when the input does not match
     */
    public static List<String> composedGraphPaintShape(final byte[] reference) {
        return deriveComposedShape(
                reference,
                "graphPaint",
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                AnimationAccelerationTarget.paintExeMethod(),
                AnimationAccelerationTarget.paintExeDescriptor(),
                GraphPaintMethodVisitor::new);
    }

    /**
     * Derives the rewritten {@code CMvTrack_Group_Instance.updateTrackInstance_testImpl_forFA}
     * instruction shape from official {@code CMvTrack_Group_Instance} bytes so downstream transforms
     * can verify composition against an attested baseline.
     *
     * @param reference official classfile bytes of {@link AnimationAccelerationTarget#TRACK_GROUP_INSTANCE_OWNER}
     * @param target resolved animation acceleration target metadata for the host version
     * @return rewritten {@code updateTrackInstance_testImpl_forFA} instruction shape, or {@code null}
     *     when the input does not match
     */
    public static List<String> composedGroupForFaShape(
            final byte[] reference, final AnimationAccelerationTarget target) {
        if (target == null) {
            return null;
        }
        return deriveComposedShape(
                reference,
                "groupTrack",
                AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER,
                AnimationAccelerationTarget.updateTrackInstanceForFaMethod(),
                target.updateTrackInstanceForFaDescriptor(),
                (delegate, classVersion, locals, applied) ->
                        new GroupTrackMethodVisitor(delegate, classVersion, target, true, locals, applied));
    }

    @FunctionalInterface
    private interface ComposedMethodVisitorFactory {
        MethodVisitor create(MethodVisitor delegate, int classVersion, DynamicLocalAllocator locals, int[] applied);
    }

    private static List<String> deriveComposedShape(
            final byte[] reference,
            final String contractMethodKey,
            final String owner,
            final String methodName,
            final String methodDescriptor,
            final ComposedMethodVisitorFactory visitorFactory) {
        if (reference == null) {
            return null;
        }
        try {
            final List<String> officialShape = ReviewedMethodShape.resolveExpected(
                    CONTRACT_ID, contractMethodKey, reference, owner, methodName, methodDescriptor);
            if (officialShape == null) {
                return null;
            }
            final DynamicLocalAllocator locals =
                    scratchAllocator(reference, methodName, methodDescriptor, contractMethodKey);
            final ClassReader reader = HostClassWriters.newClassReader(reference);
            final ClassWriter writer = HostClassWriters.newObjectFrameWriter(reader);
            final int[] applied = {0};
            final ClassVisitor visitor =
                    HostClassWriters.preservingClassVersion(reference, new ClassVisitor(Opcodes.ASM9, writer) {
                        private int classVersion;

                        @Override
                        public void visit(
                                final int version,
                                final int access,
                                final String name,
                                final String signature,
                                final String superName,
                                final String[] interfaces) {
                            this.classVersion = version;
                            super.visit(version, access, name, signature, superName, interfaces);
                        }

                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String name,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor delegate =
                                    super.visitMethod(access, name, descriptor, signature, exceptions);
                            if (methodName.equals(name) && methodDescriptor.equals(descriptor)) {
                                return visitorFactory.create(delegate, classVersion, locals, applied);
                            }
                            return delegate;
                        }
                    });
            reader.accept(visitor, ClassReader.EXPAND_FRAMES);
            if (applied[0] != 1) {
                return null;
            }
            return ReviewedMethodShape.readObserved(
                    CONTRACT_ID, contractMethodKey, writer.toByteArray(), owner, methodName, methodDescriptor);
        } catch (final Exception | LinkageError rejected) {
            return null;
        }
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String name,
            final Class<?> type,
            final ProtectionDomain domain,
            final byte[] bytes) {
        if (actualLoader != loader || bytes == null || !target.rewrittenOwners().contains(name)) {
            return null;
        }
        try {
            if (!HostCodeSource.matchesArtifact(domain, artifact)) {
                failure = FAILURE_SOURCE_MISMATCH;
                return null;
            }
            if (!matchesExpectedShapes(name, bytes)) {
                return null;
            }
            final byte[] rewritten = rewriteOwner(name, bytes);
            if (rewritten == null) {
                return null;
            }
            recordMatch(name);
            return rewritten;
        } catch (final Exception | LinkageError rejected) {
            final StackTraceElement[] trace = rejected.getStackTrace();
            failure =
                    rejected + FAILURE_LOCATOR_SEPARATOR + (trace.length == 0 ? NO_FRAMES_MARKER : trace[0].toString());
            return null;
        }
    }

    private byte[] rewriteOwner(final String owner, final byte[] bytes) {
        final ClassReader reader = HostClassWriters.newClassReader(bytes);
        final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
        final int[] applied = {0};
        final int expectedSitesForOwner = expectedSitesForOwner(owner);
        final ClassVisitor visitor =
                HostClassWriters.preservingClassVersion(bytes, new ClassVisitor(Opcodes.ASM9, writer) {
                    private int classVersion;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.classVersion = version;
                        super.visit(version, access, name, signature, superName, interfaces);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        return adaptMethod(owner, name, descriptor, delegate, classVersion, bytes, applied);
                    }
                });
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        if (applied[0] != expectedSitesForOwner) {
            failure = FAILURE_NOT_APPLIED + " (" + owner + ": " + applied[0] + "/" + expectedSitesForOwner + ")";
            return null;
        }
        totalSites += applied[0];
        return writer.toByteArray();
    }

    private MethodVisitor adaptMethod(
            final String owner,
            final String name,
            final String descriptor,
            final MethodVisitor delegate,
            final int classVersion,
            final byte[] ownerBytes,
            final int[] applied) {
        if (AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER.equals(owner)) {
            if (AnimationAccelerationTarget.updateTrackInstanceTestImplMethod().equals(name)
                    && target.updateTrackInstanceTestImplDescriptor().equals(descriptor)) {
                return new GroupTrackMethodVisitor(
                        delegate,
                        classVersion,
                        target,
                        false,
                        scratchAllocator(ownerBytes, name, descriptor, "groupTrackTestImpl"),
                        applied);
            }
            if (AnimationAccelerationTarget.updateTrackInstanceForFaMethod().equals(name)
                    && target.updateTrackInstanceForFaDescriptor().equals(descriptor)) {
                return new GroupTrackMethodVisitor(
                        delegate,
                        classVersion,
                        target,
                        true,
                        scratchAllocator(ownerBytes, name, descriptor, "groupTrack"),
                        applied);
            }
        }
        if (AnimationAccelerationTarget.MOVIE_INFO_OWNER.equals(owner)
                && AnimationAccelerationTarget.getDisplaySubframeMethod().equals(name)
                && AnimationAccelerationTarget.getDisplaySubframeDescriptor().equals(descriptor)) {
            return new MovieInfoSubframeMethodVisitor(delegate, classVersion, movieInfoNegateSubframe, applied);
        }
        if (target.timelineUtilsOwner().equals(owner)
                && utilsTimecodeShape.methodName().equals(name)
                && "()V".equals(descriptor)) {
            return new UtilsTimecodeMethodVisitor(
                    delegate,
                    classVersion,
                    utilsTimecodeShape,
                    scratchAllocator(ownerBytes, name, descriptor, "timelineStatusTimecode"),
                    applied);
        }
        if (AnimationAccelerationTarget.HEADER_PANEL_OWNER.equals(owner)
                && AnimationAccelerationTarget.paintExeMethod().equals(name)
                && AnimationAccelerationTarget.paintExeDescriptor().equals(descriptor)) {
            return new HeaderRowEditMethodVisitor(
                    delegate, classVersion, scratchAllocator(ownerBytes, name, descriptor, "headerRowEdit"), applied);
        }
        if (AnimationAccelerationTarget.GRAPH_EDITOR_OWNER.equals(owner)) {
            if (AnimationAccelerationTarget.paintExeMethod().equals(name)
                    && AnimationAccelerationTarget.paintExeDescriptor().equals(descriptor)) {
                return new GraphPaintMethodVisitor(
                        delegate, classVersion, scratchAllocator(ownerBytes, name, descriptor, "graphPaint"), applied);
            }
            if (AnimationAccelerationTarget.drawCurveMethod().equals(name)
                    && AnimationAccelerationTarget.drawCurveDescriptor().equals(descriptor)) {
                return new GraphDrawCurveMethodVisitor(
                        delegate,
                        classVersion,
                        target,
                        graphDrawCurveShape,
                        CONTRACT.method("drawCurve"),
                        scratchAllocator(ownerBytes, name, descriptor, "drawCurve"),
                        applied);
            }
        }
        return delegate;
    }

    private int expectedSitesForOwner(final String owner) {
        if (AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER.equals(owner)
                || AnimationAccelerationTarget.GRAPH_EDITOR_OWNER.equals(owner)) {
            return 2;
        }
        return 1;
    }

    private void recordMatch(final String owner) {
        if (AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER.equals(owner)) {
            groupMatches++;
        } else if (AnimationAccelerationTarget.MOVIE_INFO_OWNER.equals(owner)) {
            movieInfoMatches++;
        } else if (target.timelineUtilsOwner().equals(owner)) {
            utilsMatches++;
        } else if (AnimationAccelerationTarget.HEADER_PANEL_OWNER.equals(owner)) {
            headerMatches++;
        } else if (AnimationAccelerationTarget.GRAPH_EDITOR_OWNER.equals(owner)) {
            graphMatches++;
        }
    }

    private boolean matchesExpectedShapes(final String owner, final byte[] bytes) {
        if (AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER.equals(owner)) {
            return matchesShape(
                            "groupTrackTestImpl",
                            bytes,
                            owner,
                            AnimationAccelerationTarget.updateTrackInstanceTestImplMethod(),
                            target.updateTrackInstanceTestImplDescriptor(),
                            groupTestImplShape)
                    && matchesShape(
                            "groupTrack",
                            bytes,
                            owner,
                            AnimationAccelerationTarget.updateTrackInstanceForFaMethod(),
                            target.updateTrackInstanceForFaDescriptor(),
                            groupForFaShape);
        }
        if (AnimationAccelerationTarget.MOVIE_INFO_OWNER.equals(owner)) {
            return matchesShape(
                    "movieInfoSubframe",
                    bytes,
                    owner,
                    AnimationAccelerationTarget.getDisplaySubframeMethod(),
                    AnimationAccelerationTarget.getDisplaySubframeDescriptor(),
                    movieInfoSubframeShape);
        }
        if (target.timelineUtilsOwner().equals(owner)) {
            return matchesShape(
                    "timelineStatusTimecode",
                    bytes,
                    owner,
                    utilsTimecodeShape.methodName(),
                    "()V",
                    utilsTimecodeShapeBytes);
        }
        if (AnimationAccelerationTarget.HEADER_PANEL_OWNER.equals(owner)) {
            return matchesShape(
                    "headerRowEdit",
                    bytes,
                    owner,
                    AnimationAccelerationTarget.paintExeMethod(),
                    AnimationAccelerationTarget.paintExeDescriptor(),
                    headerPaintShape);
        }
        if (AnimationAccelerationTarget.GRAPH_EDITOR_OWNER.equals(owner)) {
            return matchesShape(
                            "graphPaint",
                            bytes,
                            owner,
                            AnimationAccelerationTarget.paintExeMethod(),
                            AnimationAccelerationTarget.paintExeDescriptor(),
                            graphPaintShape)
                    && matchesShape(
                            "drawCurve",
                            bytes,
                            owner,
                            AnimationAccelerationTarget.drawCurveMethod(),
                            AnimationAccelerationTarget.drawCurveDescriptor(),
                            graphDrawCurveShapeBytes);
        }
        return false;
    }

    private boolean matchesShape(
            final String contractMethodKey,
            final byte[] bytes,
            final String owner,
            final String method,
            final String descriptor,
            final List<String> expected) {
        final List<String> actual =
                ReviewedMethodShape.readObserved(CONTRACT_ID, contractMethodKey, bytes, owner, method, descriptor);
        if (actual == null) {
            failure = FAILURE_METHOD_ABSENT + ": " + owner + "." + method + descriptor;
            return false;
        }
        if (!expected.equals(actual)) {
            failure = FAILURE_SHAPE_MISMATCH + ": " + owner + "." + method + descriptor;
            return false;
        }
        return true;
    }

    private byte[] requireReference(final String owner) {
        final byte[] bytes = references.get(owner);
        if (bytes == null) {
            throw new IllegalArgumentException(FAILURE_METHOD_ABSENT + ": " + owner);
        }
        return bytes;
    }

    private List<String> requireShape(
            final String contractMethodKey, final String owner, final String method, final String descriptor) {
        final List<String> shape = ReviewedMethodShape.resolveExpected(
                CONTRACT_ID, contractMethodKey, requireReference(owner), owner, method, descriptor);
        if (shape == null) {
            throw new IllegalArgumentException(FAILURE_METHOD_ABSENT + ": " + owner + "." + method + descriptor);
        }
        return shape;
    }

    private static DynamicLocalAllocator scratchAllocator(
            final byte[] bytes, final String method, final String descriptor, final String contractMethodKey) {
        final int hostMaxLocals = DynamicLocalAllocator.scanMaxLocals(bytes, method, descriptor);
        return DynamicLocalAllocator.above(
                hostMaxLocals, CONTRACT.method(contractMethodKey).scratchSlots());
    }

    private static boolean detectSubframeNegation(final byte[] movieInfoBytes) {
        final int[] formatCalls = {0};
        final ClassReader reader = HostClassWriters.newClassReader(movieInfoBytes);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (!AnimationAccelerationTarget.getDisplaySubframeMethod()
                                        .equals(name)
                                || !AnimationAccelerationTarget.getDisplaySubframeDescriptor()
                                        .equals(descriptor)) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String mName,
                                    final String mDesc,
                                    final boolean isInterface) {
                                if ("java/lang/String".equals(owner) && "format".equals(mName)) {
                                    formatCalls[0]++;
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return formatCalls[0] >= EXPECTED_FORMAT_NEG_SUBFRAME_CALLS;
    }

    private static AnimationMethodEmitters.UtilsTimecodeShape detectUtilsTimecodeShape(
            final byte[] utilsBytes, final AnimationAccelerationTarget target) {
        final String utilsOwner = target.timelineUtilsOwner();
        final String[] scanned = new String[5];
        final boolean[] scannedNeg = {false};
        final ClassReader reader = HostClassWriters.newClassReader(utilsBytes);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (!"()V".equals(descriptor)) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            boolean sawSubframe;
                            boolean sawPad5;
                            boolean sawNeg;
                            String sceneMethod;
                            String frameMethod;
                            String logOwner;
                            String lambdaOwner;

                            @Override
                            public void visitLdcInsn(final Object value) {
                                if (FMT_PAD5.equals(value)) {
                                    sawPad5 = true;
                                } else if (FMT_TIMECODE_NEG.equals(value)) {
                                    sawNeg = true;
                                }
                            }

                            @Override
                            public void visitTypeInsn(final int opcode, final String type) {
                                if (opcode == Opcodes.NEW
                                        && type.startsWith("com/live2d/cubism/view/palette/timeline/Utils/")) {
                                    lambdaOwner = type;
                                }
                            }

                            @Override
                            public void visitFieldInsn(
                                    final int opcode, final String owner, final String fName, final String fDesc) {
                                if (opcode == Opcodes.GETSTATIC && owner.startsWith("com/live2d/util/")) {
                                    logOwner = owner;
                                }
                            }

                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String mName,
                                    final String mDesc,
                                    final boolean isInterface) {
                                if (AnimationAccelerationTarget.MOVIE_INFO_OWNER.equals(owner)
                                        && AnimationAccelerationTarget.getDisplaySubframeMethod()
                                                .equals(mName)) {
                                    sawSubframe = true;
                                } else if (utilsOwner.equals(owner) && mDesc.endsWith("CSceneSource;")) {
                                    sceneMethod = mName;
                                } else if (CORE_TIMELINE_OWNER.equals(owner)
                                        && DESC_INT_VOID.equals(mDesc)
                                        && (METHOD_TIMELINE_FRAME_B.equals(mName)
                                                || METHOD_TIMELINE_FRAME_C.equals(mName))) {
                                    frameMethod = mName;
                                }
                            }

                            @Override
                            public void visitEnd() {
                                if (sawSubframe
                                        && sawPad5
                                        && sceneMethod != null
                                        && frameMethod != null
                                        && logOwner != null
                                        && lambdaOwner != null) {
                                    scanned[0] = name;
                                    scanned[1] = sceneMethod;
                                    scanned[2] = frameMethod;
                                    scanned[3] = logOwner;
                                    scanned[4] = lambdaOwner;
                                    scannedNeg[0] = sawNeg;
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (scanned[0] == null) {
            throw new IllegalArgumentException(FAILURE_METHOD_ABSENT + ": " + utilsOwner + " timecode formatter");
        }
        final String declaredUtilsOwner = TargetClassTable.value(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, target.version(), "timelineUtilsOwner");
        final String declaredSceneMethod =
                TargetClassTable.baselineValue(AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, "utilsSceneMethod");
        final String declaredFrameMethod = TargetClassTable.value(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, target.version(), "timelineFrameMethod");
        final String declaredLogOwner = TargetClassTable.value(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, target.version(), "utilsLogOwner");
        final String declaredLambdaOwner = TargetClassTable.value(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, target.version(), "utilsLambdaOwner");
        if (!declaredUtilsOwner.equals(utilsOwner)
                || !declaredSceneMethod.equals(scanned[1])
                || !declaredFrameMethod.equals(scanned[2])
                || !declaredLogOwner.equals(scanned[3])
                || !declaredLambdaOwner.equals(scanned[4])) {
            throw new IllegalArgumentException(FAILURE_SHAPE_MISMATCH
                    + ": "
                    + utilsOwner
                    + " timecode formatter symbols mismatch declared target table for "
                    + target.version());
        }
        final String scannedMethodName = scanned[0];
        final boolean supportsNegative = scannedNeg[0];
        return new AnimationMethodEmitters.UtilsTimecodeShape(
                declaredUtilsOwner,
                scannedMethodName,
                declaredSceneMethod,
                declaredFrameMethod,
                supportsNegative,
                declaredLogOwner,
                declaredLambdaOwner);
    }

    private static AnimationMethodEmitters.GraphDrawCurveShape detectGraphDrawCurveShape(final byte[] graphBytes) {
        final String[] colorDescs = {null, null};
        final ClassReader reader = HostClassWriters.newClassReader(graphBytes);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (!AnimationAccelerationTarget.drawCurveMethod().equals(name)
                                || !AnimationAccelerationTarget.drawCurveDescriptor()
                                        .equals(descriptor)) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String mName,
                                    final String mDesc,
                                    final boolean isInterface) {
                                if (AnimationAccelerationTarget.GRAPH_EDITOR_OWNER.equals(owner)) {
                                    if (GRAPH_POINT_COLOR_PREFIX.equals(mName)) {
                                        colorDescs[0] = mDesc;
                                    } else if (GRAPH_TEXT_COLOR_PREFIX.equals(mName)) {
                                        colorDescs[1] = mDesc;
                                    }
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (colorDescs[0] == null || colorDescs[1] == null) {
            throw new IllegalArgumentException(FAILURE_METHOD_ABSENT + ": GraphEditor helper descriptors");
        }
        final String declaredPointColor = TargetClassTable.baselineValue(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, "getPointColorDescriptor");
        final String declaredTextColor = TargetClassTable.baselineValue(
                AnimationAccelerationTarget.TARGET_CLASSES_RESOURCE, "getPointTextColorDescriptor");
        if (!declaredPointColor.equals(colorDescs[0]) || !declaredTextColor.equals(colorDescs[1])) {
            throw new IllegalArgumentException(
                    FAILURE_SHAPE_MISMATCH + ": GraphEditor helper descriptors mismatch declared target table");
        }
        return new AnimationMethodEmitters.GraphDrawCurveShape(declaredPointColor, declaredTextColor);
    }

    private static final class GroupTrackMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final AnimationAccelerationTarget target;
        private final boolean forFa;
        private final DynamicLocalAllocator locals;
        private final int[] applied;
        private boolean injected;
        private boolean sawHasNext;
        private Label origExitLabel;
        private Label fastExitBridge;
        private boolean exitBridged;

        GroupTrackMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final AnimationAccelerationTarget target,
                final boolean forFa,
                final DynamicLocalAllocator locals,
                final int[] applied) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.target = target;
            this.forFa = forFa;
            this.locals = locals;
            this.applied = applied;
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            super.visitFieldInsn(opcode, owner, name, descriptor);
            if (!injected
                    && opcode == Opcodes.GETFIELD
                    && AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER.equals(owner)
                    && FIELD_TRACK_CHILDREN.equals(name)) {
                injected = true;
                fastExitBridge = new Label();
                AnimationMethodEmitters.emitGroupIndexedLoop(mv, classVersion, target, forFa, locals, fastExitBridge);
            }
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String descriptor, final boolean itf) {
            if (injected && !exitBridged && ITERATOR_OWNER.equals(owner) && METHOD_HAS_NEXT.equals(name)) {
                sawHasNext = true;
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, itf);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (sawHasNext && opcode == Opcodes.IFEQ && origExitLabel == null) {
                origExitLabel = label;
                sawHasNext = false;
            }
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            super.visitLabel(label);
            if (injected && !exitBridged && label == origExitLabel) {
                exitBridged = true;
                mv.visitLabel(fastExitBridge);
                applied[0]++;
            }
        }
    }

    private static final class MovieInfoSubframeMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final boolean negateNegative;
        private final int[] applied;

        MovieInfoSubframeMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final boolean negateNegative,
                final int[] applied) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.negateNegative = negateNegative;
            this.applied = applied;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            AnimationMethodEmitters.emitSubframeFastPath(mv, classVersion, negateNegative, fallback);
            mv.visitLabel(fallback);
            applied[0]++;
        }
    }

    private static final class UtilsTimecodeMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final AnimationMethodEmitters.UtilsTimecodeShape shape;
        private final DynamicLocalAllocator locals;
        private final int[] applied;

        UtilsTimecodeMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final AnimationMethodEmitters.UtilsTimecodeShape shape,
                final DynamicLocalAllocator locals,
                final int[] applied) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.shape = shape;
            this.locals = locals;
            this.applied = applied;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            AnimationMethodEmitters.emitTimelineStatusTimecodeFastPath(mv, classVersion, shape, locals, fallback);
            mv.visitLabel(fallback);
            applied[0]++;
        }
    }

    private static final class HeaderRowEditMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final int primaryLocal;
        private final int secondaryLocal;
        private final int[] applied;
        private boolean justCalledDisplayFrame;
        private boolean counted;

        HeaderRowEditMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final DynamicLocalAllocator locals,
                final int[] applied) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.primaryLocal = locals.allocateSingle();
            this.secondaryLocal = locals.allocateSingle();
            this.applied = applied;
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String descriptor, final boolean itf) {
            justCalledDisplayFrame = AnimationAccelerationTarget.MOVIE_INFO_OWNER.equals(owner)
                    && METHOD_GET_DISPLAY_FRAME.equals(name)
                    && DESC_GET_DISPLAY_FRAME.equals(descriptor);
            super.visitMethodInsn(opcode, owner, name, descriptor, itf);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name,
                final String descriptor,
                final Handle bootstrapMethodHandle,
                final Object... bootstrapMethodArguments) {
            final boolean prevDisplayFrame = justCalledDisplayFrame;
            justCalledDisplayFrame = false;
            if (MAKE_CONCAT.equals(name)
                    && bootstrapMethodArguments.length >= 1
                    && bootstrapMethodArguments[0] instanceof String recipe) {
                if (DESC_STR_TO_STR.equals(descriptor) && RECIPE_NEG_ZERO.equals(recipe)) {
                    AnimationMethodEmitters.emitRulerNegZeroConcat(
                            mv,
                            classVersion,
                            primaryLocal,
                            () -> super.visitInvokeDynamicInsn(
                                    name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments));
                    markApplied();
                    return;
                }
                if (DESC_INT_STR_TO_STR.equals(descriptor) && RECIPE_SEC_SUB.equals(recipe)) {
                    AnimationMethodEmitters.emitRulerSecSubConcat(
                            mv,
                            classVersion,
                            primaryLocal,
                            secondaryLocal,
                            () -> super.visitInvokeDynamicInsn(
                                    name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments));
                    markApplied();
                    return;
                }
                if (prevDisplayFrame && DESC_INT_TO_STR.equals(descriptor) && RECIPE_FRAME.equals(recipe)) {
                    AnimationMethodEmitters.emitRulerFrameConcat(
                            mv,
                            classVersion,
                            primaryLocal,
                            () -> super.visitInvokeDynamicInsn(
                                    name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments));
                    markApplied();
                    return;
                }
            }
            super.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments);
        }

        private void markApplied() {
            if (!counted) {
                counted = true;
                applied[0]++;
            }
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            justCalledDisplayFrame = false;
            super.visitVarInsn(opcode, varIndex);
        }

        @Override
        public void visitInsn(final int opcode) {
            justCalledDisplayFrame = false;
            super.visitInsn(opcode);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            justCalledDisplayFrame = false;
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            justCalledDisplayFrame = false;
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            justCalledDisplayFrame = false;
            super.visitLdcInsn(value);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            justCalledDisplayFrame = false;
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            justCalledDisplayFrame = false;
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            justCalledDisplayFrame = false;
            super.visitLabel(label);
        }
    }

    private static final class GraphPaintMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final int dfLocal;
        private final int doubleLocal;
        private final int[] applied;
        private boolean counted;

        GraphPaintMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final DynamicLocalAllocator locals,
                final int[] applied) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.dfLocal = locals.allocateRef();
            this.doubleLocal = locals.allocateDouble();
            this.applied = applied;
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String descriptor, final boolean itf) {
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && AnimationMethodEmitters.DECIMAL_FORMAT_OWNER.equals(owner)
                    && AnimationMethodEmitters.DECIMAL_FORMAT_METHOD.equals(name)
                    && AnimationMethodEmitters.DECIMAL_FORMAT_DESC.equals(descriptor)) {
                AnimationMethodEmitters.emitDecimalFormatCall(mv, classVersion, dfLocal, doubleLocal);
                if (!counted) {
                    counted = true;
                    applied[0]++;
                }
                return;
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, itf);
        }
    }

    private static final class GraphDrawCurveMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final AnimationAccelerationTarget target;
        private final AnimationMethodEmitters.GraphDrawCurveShape shape;
        private final BytecodeContractTable.MethodContract drawCurveContract;
        private final DynamicLocalAllocator locals;
        private final int fallbackDfLocal;
        private final int fallbackDoubleLocal;
        private final int[] applied;
        private boolean sawBezierColor;
        private boolean enteredBlock;
        private int listSizeCalls;
        private boolean awaitExitJump;
        private Label origDotExitLabel;
        private Label fastDotExitBridge;
        private boolean bridged;

        GraphDrawCurveMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final AnimationAccelerationTarget target,
                final AnimationMethodEmitters.GraphDrawCurveShape shape,
                final BytecodeContractTable.MethodContract drawCurveContract,
                final DynamicLocalAllocator locals,
                final int[] applied) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.target = target;
            this.shape = shape;
            this.drawCurveContract = drawCurveContract;
            this.locals = locals;
            this.fallbackDfLocal = locals.allocateRef();
            this.fallbackDoubleLocal = locals.allocateDouble();
            this.applied = applied;
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (opcode == Opcodes.GETSTATIC
                    && AnimationAccelerationTarget.GRAPH_EDITOR_OWNER.equals(owner)
                    && FIELD_BEZIER_HANDLE_COLOR.equals(name)) {
                sawBezierColor = true;
            }
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (sawBezierColor && !enteredBlock && opcode == Opcodes.NEW && ARRAY_LIST_OWNER.equals(type)) {
                enteredBlock = true;
                final Label fallbackStart = new Label();
                fastDotExitBridge = new Label();
                AnimationMethodEmitters.emitActiveGate(mv, classVersion, fallbackStart);
                AnimationMethodEmitters.emitGraphCurveCulledFastPath(
                        mv, classVersion, target, shape, drawCurveContract, locals, fastDotExitBridge);
                mv.visitLabel(fallbackStart);
            }
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String descriptor, final boolean itf) {
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && AnimationMethodEmitters.DECIMAL_FORMAT_OWNER.equals(owner)
                    && AnimationMethodEmitters.DECIMAL_FORMAT_METHOD.equals(name)
                    && AnimationMethodEmitters.DECIMAL_FORMAT_DESC.equals(descriptor)) {
                AnimationMethodEmitters.emitDecimalFormatCall(mv, classVersion, fallbackDfLocal, fallbackDoubleLocal);
                return;
            }
            if (enteredBlock
                    && !bridged
                    && opcode == Opcodes.INVOKEINTERFACE
                    && LIST_OWNER.equals(owner)
                    && METHOD_SIZE.equals(name)
                    && DESC_INT_VOID.equals(descriptor)) {
                listSizeCalls++;
                if (listSizeCalls == 2) {
                    awaitExitJump = true;
                }
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, itf);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (awaitExitJump && opcode == Opcodes.IF_ICMPGE && origDotExitLabel == null) {
                origDotExitLabel = label;
                awaitExitJump = false;
            }
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            super.visitLabel(label);
            if (enteredBlock && !bridged && label == origDotExitLabel) {
                bridged = true;
                mv.visitLabel(fastDotExitBridge);
                applied[0]++;
            }
        }
    }
}
