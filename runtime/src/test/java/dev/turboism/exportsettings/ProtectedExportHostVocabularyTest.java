package dev.turboism.exportsettings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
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
    void everyReviewedVersionRosterIsDisjointSubsetOfFullRosterWithConsistentFeatureGates() {
        assertEquals(
                21,
                dev.turboism.mapping.verification.ProtectedExportCapabilities.reviewedVersions()
                        .size(),
                "all 21 reviewed Cubism versions must be declared in ProtectedExportCapabilities");

        for (String version : dev.turboism.mapping.verification.ProtectedExportCapabilities.reviewedVersions()) {
            final Set<String> required = VerifiedProtectedExportHostOperations.requiredAliasesFor(version);
            final Set<String> methods = VerifiedProtectedExportHostOperations.methodAliasesUsedFor(version);
            final Set<String> classes = VerifiedProtectedExportHostOperations.classAliasesUsedFor(version);
            final var gates = VerifiedProtectedExportHostOperations.featureGatesFor(version);

            assertTrue(
                    VerifiedProtectedExportHostOperations.REQUIRED_ALIASES.containsAll(required),
                    version + " roster must stay a subset of the full roster");
            assertTrue(
                    VerifiedProtectedExportHostOperations.methodAliasesUsed().containsAll(methods),
                    version + " method aliases must stay a subset of the full method aliases");
            assertTrue(
                    VerifiedProtectedExportHostOperations.classAliasesUsed().containsAll(classes),
                    version + " class aliases must stay a subset of the full class aliases");
            assertEquals(
                    required,
                    union(methods, classes),
                    version + " roster must be exactly its method plus class aliases");
            assertTrue(Collections.disjoint(methods, classes), version + " method and class aliases must be disjoint");
            assertTrue(
                    required.containsAll(gates.keySet()),
                    version + " feature gates must all be present in its required aliases");
        }

        // Exact profile sizes across the 3 reviewed release lines:
        assertEquals(
                205,
                VerifiedProtectedExportHostOperations.requiredAliasesFor("5.0.00")
                        .size());
        assertEquals(
                8,
                VerifiedProtectedExportHostOperations.featureGatesFor("5.0.00").size());
        assertEquals(
                207,
                VerifiedProtectedExportHostOperations.requiredAliasesFor("5.2.03")
                        .size());
        assertEquals(
                9,
                VerifiedProtectedExportHostOperations.featureGatesFor("5.2.03").size());
        assertEquals(
                223,
                VerifiedProtectedExportHostOperations.requiredAliasesFor("5.3.03")
                        .size());
        assertEquals(
                12,
                VerifiedProtectedExportHostOperations.featureGatesFor("5.3.03").size());

        // Unreviewed versions fail closed with empty rosters and gates:
        assertTrue(VerifiedProtectedExportHostOperations.requiredAliasesFor("5.9.99")
                .isEmpty());
        assertTrue(
                VerifiedProtectedExportHostOperations.featureGatesFor("5.9.99").isEmpty());
        assertTrue(
                VerifiedProtectedExportHostOperations.requiredAliasesFor(null).isEmpty());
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
