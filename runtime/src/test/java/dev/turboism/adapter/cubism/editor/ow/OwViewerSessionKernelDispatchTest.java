package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Verifies the {@link ClassValue}-backed member dispatch every {@code OWViewer} bridge shares. */
final class OwViewerSessionKernelDispatchTest {

    static class BaseHost {
        private int inheritedSecret = 7;

        public String baseName() {
            return "base";
        }
    }

    static final class DerivedHost extends BaseHost {
        private int ownSecret = 11;
        private Integer groupIndex;
        private String linkPartId;

        public void a(final Integer groupIndex) {
            this.groupIndex = groupIndex;
        }

        public void a(final String linkPartId) {
            this.linkPartId = linkPartId;
        }

        public String combine(final int index, final Object replacement) {
            return index + ":" + replacement;
        }

        public void assignPair(final Integer index, final Object replacement) {
            this.groupIndex = index;
            this.linkPartId = String.valueOf(replacement);
        }

        public String fail() {
            throw new IllegalStateException("host-boom");
        }

        public String loud(final String value) throws IOException {
            throw new IOException("checked-boom:" + value);
        }
    }

    enum BlendEnum {
        ADD
    }

    static final class ParamHost {
        private BlendEnum blend;
        private float value;

        public void a(final BlendEnum blend) {
            this.blend = blend;
        }

        public void a(final float value) {
            this.value = value;
        }
    }

    static final class CandidateHost {
        private boolean first;
        private boolean second;

        public void start(final Object motion, final Object hintBoard, final Object soundFile) {
            this.first = true;
        }

        public void start(final String text, final Object hintBoard, final Object soundFile) {
            this.second = true;
        }

        Set<String> invoked() {
            final Set<String> out = new LinkedHashSet<>();
            if (first) {
                out.add("first");
            }
            if (second) {
                out.add("second");
            }
            return out;
        }
    }

    static final class StaticHost {
        private StaticHost() {}

        static String of(final String value) {
            return "static:" + value;
        }
    }

    static final class ConstructedHost {
        private final String label;

        private ConstructedHost() {
            this("");
        }

        private ConstructedHost(final String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    @Test
    void zeroArgLookupResolvesInheritedMembersAndCachesMisses() {
        final DerivedHost host = new DerivedHost();

        assertEquals("base", OwViewerSessionKernel.invokeZeroArgOrNull(host, "baseName"));
        assertNull(OwViewerSessionKernel.invokeZeroArgOrNull(host, "absentAccessor"));
        assertNull(OwViewerSessionKernel.invokeZeroArgOrNull(null, "baseName"));
        assertNull(OwViewerSessionKernel.invokeZeroArgOrNull(host, " "));

        assertSame(
                OwViewerMemberCache.zeroArgMember(DerivedHost.class, "baseName").orElseThrow(),
                OwViewerMemberCache.zeroArgMember(DerivedHost.class, "baseName").orElseThrow());
        assertTrue(OwViewerMemberCache.zeroArgMember(DerivedHost.class, "absentAccessor")
                .isEmpty());
    }

    @Test
    void requiredInvocationUnwrapsHostFailuresAndFailsClosedWhenAbsent() {
        final DerivedHost host = new DerivedHost();

        assertEquals(
                "3:value",
                OwViewerSessionKernel.invokeRequired(
                        host, "combine", new Class<?>[] {int.class, Object.class}, new Object[] {3, "value"}));

        final IllegalStateException unchecked = assertThrows(
                IllegalStateException.class,
                () -> OwViewerSessionKernel.invokeRequired(host, "fail", new Class<?>[0], new Object[0]));
        assertEquals("host-boom", unchecked.getMessage());

        final IllegalStateException checked = assertThrows(
                IllegalStateException.class,
                () -> OwViewerSessionKernel.invokeRequired(
                        host, "loud", new Class<?>[] {String.class}, new Object[] {"x"}));
        assertEquals("Host invocation failed: loud", checked.getMessage());
        assertInstanceOf(IOException.class, checked.getCause());
        assertEquals("checked-boom:x", checked.getCause().getMessage());

        final IllegalStateException absent = assertThrows(
                IllegalStateException.class,
                () -> OwViewerSessionKernel.invokeRequired(host, "absentMethod", new Class<?>[0], new Object[0]));
        assertTrue(absent.getMessage().endsWith("is unavailable."));
        assertInstanceOf(NoSuchMethodException.class, absent.getCause());
    }

    @Test
    void optionalInvocationReturnsNullForAbsentMembersAndKeepsHostFailures() {
        final DerivedHost host = new DerivedHost();

        assertNull(OwViewerSessionKernel.invokeOptional(host, "absentMethod", new Class<?>[0], new Object[0]));
        assertNull(OwViewerSessionKernel.invokeOptional(null, "baseName", new Class<?>[0], new Object[0]));
        assertEquals("base", OwViewerSessionKernel.invokeOptional(host, "baseName", new Class<?>[0], new Object[0]));

        final IllegalStateException unchecked = assertThrows(
                IllegalStateException.class,
                () -> OwViewerSessionKernel.invokeOptional(host, "fail", new Class<?>[0], new Object[0]));
        assertEquals("host-boom", unchecked.getMessage());
    }

    @Test
    void singleArgLookupKeepsNullableOverloadsOnDistinctCacheEntries() throws Exception {
        final DerivedHost host = new DerivedHost();

        OwViewerSessionKernel.invokeSingleArgByName(host, "a", Integer.valueOf(4));
        assertEquals(4, host.groupIndex);
        OwViewerSessionKernel.invokeSingleArgByName(host, "a", "link-1");
        assertEquals("link-1", host.linkPartId);

        OwViewerSessionKernel.invokeTwoArgByName(host, "assignPair", Integer.valueOf(6), "pair");
        assertEquals(6, host.groupIndex);
        assertEquals("pair", host.linkPartId);

        final OwViewerMemberCache.HostMember integerSetter = OwViewerMemberCache.nullableSetter(
                        DerivedHost.class, "a", Integer.class, true)
                .orElseThrow();
        final OwViewerMemberCache.HostMember stringSetter = OwViewerMemberCache.nullableSetter(
                        DerivedHost.class, "a", String.class, true)
                .orElseThrow();
        assertNotNull(integerSetter);
        assertNotNull(stringSetter);

        integerSetter.invoke(host, new Object[] {null});
        assertNull(host.groupIndex);
        assertEquals("pair", host.linkPartId);

        stringSetter.invoke(host, new Object[] {null});
        assertNull(host.linkPartId);

        assertTrue(OwViewerMemberCache.nullableSetter(DerivedHost.class, "absentSetter", String.class, true)
                .isEmpty());
    }

    @Test
    void enumParameterTypeFindsTheBlendOverloadOnce() {
        final ParamHost host = new ParamHost();

        assertEquals(Optional.of(BlendEnum.class), OwViewerMemberCache.enumParameterType(ParamHost.class, "a"));
        assertEquals(Optional.of(BlendEnum.class), OwViewerMemberCache.enumParameterType(ParamHost.class, "a"));
        assertTrue(OwViewerMemberCache.enumParameterType(ParamHost.class, "absentMethod")
                .isEmpty());

        OwViewerSessionKernel.invokeSingleArgByName(host, "a", BlendEnum.ADD);
        assertEquals(BlendEnum.ADD, host.blend);
    }

    @Test
    void fieldReadsWalkSuperclassesAndCacheNegativeLookups() {
        final DerivedHost host = new DerivedHost();

        assertEquals(7, OwViewerSessionKernel.readFieldOrNull(host, "inheritedSecret"));
        assertEquals(11, OwViewerSessionKernel.readFieldOrNull(host, "ownSecret"));
        assertNull(OwViewerSessionKernel.readFieldOrNull(host, "absentField"));
        assertNull(OwViewerSessionKernel.readFieldOrNull(null, "ownSecret"));
        assertNull(OwViewerSessionKernel.readFieldOrNull(host, ""));

        // A Class instance carries no host field named "value", matching the historical read behavior.
        assertNull(OwViewerSessionKernel.readFieldOrNull(String.class, "value"));
    }

    @Test
    void staticAndConstructorDispatchResolveThroughCachedHandles() {
        assertEquals("static:x", OwViewerSessionKernel.invokeStaticSingleArg(StaticHost.class, "of", "x"));

        final Object zeroArg = OwViewerSessionKernel.newInstanceZeroArg(ConstructedHost.class);
        assertInstanceOf(ConstructedHost.class, zeroArg);
        assertEquals("", ((ConstructedHost) zeroArg).label());

        final Object singleArg = OwViewerSessionKernel.newInstanceSingleArg(ConstructedHost.class, "label");
        assertInstanceOf(ConstructedHost.class, singleArg);
        assertEquals("label", ((ConstructedHost) singleArg).label());

        final IllegalStateException absent = assertThrows(
                IllegalStateException.class,
                () -> OwViewerSessionKernel.newInstanceSingleArg(StringBuilder.class, new File("x")));
        assertTrue(absent.getMessage().startsWith("Unable to instantiate "));
    }

    @Test
    void declaredCandidatesReturnEveryOverloadWithoutRescanning() throws Exception {
        final CandidateHost host = new CandidateHost();

        final List<OwViewerMemberCache.HostMember> members =
                OwViewerMemberCache.declaredCandidates(CandidateHost.class, "start", 3);
        assertEquals(2, members.size());
        assertSame(members, OwViewerMemberCache.declaredCandidates(CandidateHost.class, "start", 3));

        for (final OwViewerMemberCache.HostMember member : members) {
            member.invoke(host, "motion", null, null);
        }
        assertEquals(Set.of("first", "second"), host.invoked());
        assertTrue(OwViewerMemberCache.declaredCandidates(CandidateHost.class, "start", 2)
                .isEmpty());
    }

    @Test
    void steadyStateDispatchPerformsNoRepeatedMetadataScans() {
        final DerivedHost host = new DerivedHost();
        OwViewerSessionKernel.invokeZeroArgOrNull(host, "baseName");
        OwViewerSessionKernel.invokeRequired(
                host, "combine", new Class<?>[] {int.class, Object.class}, new Object[] {1, "x"});
        OwViewerSessionKernel.invokeSingleArgByName(host, "a", "warm");
        OwViewerSessionKernel.invokeTwoArgByName(host, "assignPair", Integer.valueOf(2), "warm");
        OwViewerSessionKernel.readFieldOrNull(host, "ownSecret");
        OwViewerSessionKernel.invokeStaticSingleArg(StaticHost.class, "of", "warm");
        OwViewerMemberCache.enumParameterType(ParamHost.class, "a");
        OwViewerMemberCache.declaredCandidates(CandidateHost.class, "start", 3);

        final long warmResolutions = OwViewerMemberCache.coldResolutionCount();
        for (int iteration = 0; iteration < 500; iteration++) {
            assertEquals("base", OwViewerSessionKernel.invokeZeroArgOrNull(host, "baseName"));
            assertEquals(
                    "1:x",
                    OwViewerSessionKernel.invokeRequired(
                            host, "combine", new Class<?>[] {int.class, Object.class}, new Object[] {1, "x"}));
            OwViewerSessionKernel.invokeSingleArgByName(host, "a", "loop");
            assertEquals(11, OwViewerSessionKernel.readFieldOrNull(host, "ownSecret"));
            assertEquals("static:loop", OwViewerSessionKernel.invokeStaticSingleArg(StaticHost.class, "of", "loop"));
        }
        assertEquals(warmResolutions, OwViewerMemberCache.coldResolutionCount());
    }
}
