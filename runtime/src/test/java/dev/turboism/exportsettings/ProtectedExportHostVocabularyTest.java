package dev.turboism.exportsettings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ProtectedExportVerificationManifest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins {@link ProtectedExportHostVocabulary} to the alias roster the operations facade admits.
 *
 * <p>The vocabulary and the roster are two halves of one admission contract: the roster is what
 * {@code VerifiedMemberResolver.authorizes} must cover before the protected-export slice comes
 * up, and the vocabulary is what every resolve call names. A constant that exists but is never
 * rostered narrows the admission silently, a literal declared twice drifts the moment one copy is
 * edited, and a literal outside the reviewed namespace can never match a record. Each of those is
 * rejected here instead of on a user's host.</p>
 */
class ProtectedExportHostVocabularyTest {

    private static final String REVIEWED_NAMESPACE = "cubism.protected-export.";

    @Test
    void everyDeclaredAliasIsRosteredExactlyOnceAcrossMethodAndClassAliases() {
        final Set<String> methodAliases = VerifiedProtectedExportHostOperations.methodAliasesUsed();
        final Set<String> classAliases = VerifiedProtectedExportHostOperations.classAliasesUsed();
        final Set<String> roster = new HashSet<>(methodAliases);
        roster.addAll(classAliases);

        assertEquals(declaredAliases(), roster, "the alias roster must be exactly the declared vocabulary");
        assertTrue(
                Collections.disjoint(methodAliases, classAliases),
                "a declared alias must be rostered as either a method or a class alias, never both");
    }

    @Test
    void everyReviewedVersionRosterIsAConsistentSubsetOfTheFullVocabulary() {
        for (String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Set<String> required = VerifiedProtectedExportHostOperations.requiredAliasesFor(version);
            final Set<String> methods = VerifiedProtectedExportHostOperations.methodAliasesUsedFor(version);
            final Set<String> classes = VerifiedProtectedExportHostOperations.classAliasesUsedFor(version);
            final Map<String, String> gates = VerifiedProtectedExportHostOperations.featureGatesFor(version);

            assertTrue(
                    VerifiedProtectedExportHostOperations.REQUIRED_ALIASES.containsAll(required),
                    "version " + version + " roster must stay a subset of the full roster");
            assertTrue(
                    VerifiedProtectedExportHostOperations.methodAliasesUsed().containsAll(methods),
                    "version " + version + " method aliases must stay a subset of the full method aliases");
            assertTrue(
                    VerifiedProtectedExportHostOperations.classAliasesUsed().containsAll(classes),
                    "version " + version + " class aliases must stay a subset of the full class aliases");
            assertEquals(
                    required,
                    union(methods, classes),
                    "version " + version + " roster must be exactly method plus class aliases");
            assertTrue(
                    Collections.disjoint(methods, classes),
                    "version " + version + " method and class aliases must stay disjoint");
            assertTrue(
                    required.containsAll(gates.keySet()),
                    "version " + version + " feature gates must only reference admitted aliases");
            assertEquals(
                    ProtectedExportVerificationManifest.aliasesForVersion(version)
                            .orElseThrow(),
                    required,
                    "version " + version + " roster must match ProtectedExportVerificationManifest");
            // Closed security allowlist contract: each frozen Cubism Editor release line admits an exact,
            // audited protected-export alias roster and feature-gate count so accidental expansion fails closed.
            if (version.startsWith("5.0.")) {
                assertEquals(211, required.size(), "5.0.x roster size for " + version);
                assertEquals(8, gates.size(), "5.0.x feature gate count for " + version);
            } else if (version.startsWith("5.1.") || version.startsWith("5.2.")) {
                assertEquals(213, required.size(), "5.1.x/5.2.x roster size for " + version);
                assertEquals(9, gates.size(), "5.1.x/5.2.x feature gate count for " + version);
            } else {
                assertEquals(229, required.size(), "5.3.x roster size for " + version);
                assertEquals(12, gates.size(), "5.3.x feature gate count for " + version);
            }
        }
        assertEquals(
                VerifiedProtectedExportHostOperations.REQUIRED_ALIASES,
                VerifiedProtectedExportHostOperations.requiredAliasesFor("9.9.99"),
                "unreviewed versions must fall back to the full roster so authorization fails closed");
    }

    @Test
    void everyAliasStaysInsideTheReviewedProtectedExportNamespace() {
        final List<String> outside = new ArrayList<>();
        for (String alias : declaredInDeclarationOrder()) {
            if (!alias.startsWith(REVIEWED_NAMESPACE)) {
                outside.add(alias);
            }
        }

        assertTrue(outside.isEmpty(), "aliases outside " + REVIEWED_NAMESPACE + ": " + outside);
    }

    @Test
    void noTwoConstantsDeclareTheSameAliasLiteral() {
        final Set<String> seen = new HashSet<>();
        final Set<String> duplicated = new LinkedHashSet<>();
        for (String alias : declaredInDeclarationOrder()) {
            if (!seen.add(alias)) {
                duplicated.add(alias);
            }
        }

        assertTrue(duplicated.isEmpty(), "aliases declared by more than one constant: " + duplicated);
    }

    private static Set<String> union(final Set<String> first, final Set<String> second) {
        final Set<String> union = new HashSet<>(first);
        union.addAll(second);
        return union;
    }

    private static Set<String> declaredAliases() {
        return new HashSet<>(declaredInDeclarationOrder());
    }

    /** The alias literals the vocabulary declares, in declaration order. */
    private static List<String> declaredInDeclarationOrder() {
        final List<String> aliases = new ArrayList<>();
        for (Field field : ProtectedExportHostVocabulary.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) || field.getType() != String.class) {
                continue;
            }
            try {
                field.setAccessible(true);
                aliases.add((String) field.get(null));
            } catch (IllegalAccessException failure) {
                throw new AssertionError("the vocabulary constant is not readable: " + field.getName(), failure);
            }
        }
        return aliases;
    }
}
