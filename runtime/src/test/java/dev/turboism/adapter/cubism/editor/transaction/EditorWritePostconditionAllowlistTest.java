package dev.turboism.adapter.cubism.editor.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Enforces that every authoring write and animation timeline write declares a non-vacuous native
 * readback postcondition.
 *
 * <p>No production authoring write may remain {@link EditorAuthoringWrite.Postcondition#ADMISSION_ONLY},
 * no {@code .verifyApplied(...)} predicate may be constant-true or a trivial container/raw-getter
 * non-null check, and every {@code EditorTimelineAccessCore} write caller must supply a non-vacuous
 * postcondition predicate.</p>
 */
class EditorWritePostconditionAllowlistTest {

    /** Every site that only verifies admission must be empty once all writes verify readbacks. */
    private static final Set<String> ADMISSION_ONLY_SITES = Set.of();

    /** The same exception expressed as operation identities; must remain empty. */
    private static final Set<String> ADMISSION_ONLY_OPERATION_IDS = Set.of();

    /** Every write that reads its result back, so a missing readback is visible as a site change. */
    private static final Set<String> READBACK_SITES = Set.of(
            "EditorAliasAccess#cubism.alias.write",
            "EditorArtPathPointBindingAccess#cubism.art-path.point-binding",
            "EditorBackedCubismModelAccess#turboism.cubism.parameter.set-value",
            "EditorDefaultKeyformLockAccess#cubism.model.set-default-keyform-locked",
            "EditorModelProfileAccess#cubism.model.set-name",
            "EditorMorphTargetAccess#cubism.morph-target.set-parameter",
            "EditorNativeControlAppearanceAccess#cubism.model.set-native-label-color",
            "EditorObjectBatchRenameAccess#cubism.hierarchy.write",
            "EditorObjectHierarchyEditAccess#cubism.hierarchy.write",
            "EditorObjectInspectorAccess#cubism.deformer.change-target",
            "EditorObjectInspectorAccess#cubism.object.inspector-write",
            "EditorObjectWriteAccess#cubism.art-mesh.set-target-deformer",
            "EditorObjectWriteAccess#cubism.object.write-envelope",
            "EditorParameterBindingAccess#operationId",
            "EditorParameterBindingBatchAccess#cubism.parameter-binding.mutate-batch",
            "EditorParameterBindingBatchAccess#cubism.parameter-binding.mutate-morph",
            "EditorParameterCombinedAccess#cubism.parameter.combine-edit",
            "EditorParameterDefinitionWriteAccess#turboism.cubism.parameter.set-decimal-places",
            "EditorParameterDefinitionWriteAccess#turboism.cubism.parameter.set-description",
            "EditorParameterDefinitionWriteAccess#turboism.cubism.parameter.update-definition",
            "EditorParameterInterpolationAccess#operationId",
            "EditorParameterStructureAccess#cubism.parameter.structure-edit",
            "EditorParameterStructureAccess#cubism.parameter.structure-edit-batch",
            "EditorPartOpacityWriteOps#cubism.part.basic-setting-write",
            "EditorPartOpacityWriteOps#cubism.part.inspector-write",
            "EditorPartOpacityWriteOps#cubism.part.keyform-write",
            "EditorPartOpacityWriteOps#cubism.part.set-opacity",
            "EditorPartStructureAccess#cubism.part.structure-edit",
            "EditorTextureAtlasAppendAccess#cubism.texture.write",
            "EditorTextureLibraryAccess#cubism.texture.write",
            "EditorTextureModeAndAtlasRestoreAccess#cubism.texture.write",
            "EditorTextureModelImageInputAccess#cubism.texture.write",
            "NativeAutoFaceBridge#cubism.model.auto-face.adjust-motion-sliders",
            "NativeAutoFaceBridge#cubism.model.auto-face.create-deformers",
            "NativeAutoFaceBridge#cubism.model.auto-face.generate-motion",
            "NativeAutoYureBridge#cubism.model.auto-yure.apply",
            "NativeAutoYureBridge#cubism.model.auto-yure.remove",
            "NativeBlendShapeBridge#cubism.object.blend-shapes",
            "NativeDeformPathBridge#cubism.deform-path.create",
            "NativeDeformPathBridge#cubism.deform-path.remove",
            "NativeDeformPathBridge#cubism.deform-path.update",
            "NativeDeformerDeleteAndReflectBridge#cubism.deformer.delete-and-reflect",
            "NativeDeformerLifecycleBridge#cubism.deformer.add-rotation-parameter",
            "NativeDeformerLifecycleBridge#cubism.deformer.auto-create",
            "NativeDeformerLifecycleBridge#cubism.deformer.reshape",
            "NativeDeformerLifecycleBridge#cubism.deformer.smart-expand",
            "NativeDeformerOriginalShapeBridge#cubism.deformer.delete-original-shape",
            "NativeDeformerOriginalShapeBridge#cubism.deformer.original-shape.lock-auto-refresh",
            "NativeDeformerOriginalShapeBridge#cubism.deformer.original-shape.set-auto-refresh",
            "NativeDeformerOriginalShapeBridge#cubism.deformer.restore-original-shape",
            "NativeDeformerOriginalShapeBridge#cubism.deformer.update-original-shape",
            "NativeEffectParameterGroupsBridge#cubism.model.effect-parameter-groups.replace",
            "NativeMirrorOperations#turboism.cubism.mirror.duplicate-mirrored",
            "NativeMirrorOperations#turboism.cubism.mirror.sync-now",
            "NativeModelTemplateBridge#cubism.template.apply",
            "NativeMotionSyncBridge#cubism.model.motion-sync.replace",
            "NativePhysicsBridge#cubism.model.physics.replace",
            "NativePhysicsPresetStore#physics.applyPreset",
            "NativePhysicsSimulationEngine#physics.adjustOutputScale",
            "NativePhysicsSimulationEngine#physics.cleanInvalidParameters",
            "NativePhysicsSimulationEngine#physics.importJson",
            "NativePhysicsSimulationEngine#physics.resetCalculationFps",
            "NativePhysicsWindowController#cubism.model.physics.replace-cursor-tracking",
            "NativeRandomPoseBridge#cubism.model.physics.update-random-pose",
            "NativeRotate3DBridge#cubism.model.rotate-3d.apply",
            "NativeRotate3DBridge#cubism.model.rotate-3d.remove",
            "NativeSceneBlendingBridge#cubism.model.physics.manage-playlists",
            "NativeSkinningBridge#cubism.skinning.apply",
            "NativeSkinningBridge#cubism.skinning.apply-from-deform-path",
            "NativeSkinningBridge#cubism.skinning.apply-multi",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.convert-to-line",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.import",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.move-point",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.remove",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.remove-point",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.reverse-line-direction",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.set-calculation-order",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.split-line",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.upsert",
            "ParameterControllerWriteDispatchSupport#cubism.model.parameter-controller.upsert-point",
            "VerifiedSnapshotCommandExecutor#cubism.file.csv-import-model-ids",
            "VerifiedSnapshotCommandExecutor#cubism.file.csv-import-model-ids-parameter",
            "VerifiedTextureAtlasLayoutProviderEngine#cubism.texture-atlas.layout");

    /**
     * Sites whose operation id is computed per target family (one write shape for several
     * {@code cubism.<family>.parameter-binding} identities). Each is keyed by its local variable
     * name; any other non-constant first argument still fails the scan.
     */
    private static final Set<String> COMPUTED_OPERATION_ID_SITES =
            Set.of("EditorParameterBindingAccess#operationId", "EditorParameterInterpolationAccess#operationId");

    private static final Pattern TIMELINE_WRITE_CALL = Pattern.compile(
            "\\bcore\\s*\\.\\s*(writeWithLambdaUndo|writeWithSceneBasicDataUndo|writeBatch|write)\\s*\\(");
    private static final Pattern TIMELINE_FORWARDING_CALL =
            Pattern.compile("(?<!void )\\b(mutateSceneBasicData|mutateTrack)\\s*\\(");
    private static final Pattern DISPATCH_CALL = Pattern.compile("EditorHostThread\\s*\\.\\s*dispatch\\s*\\(");
    private static final Pattern RESOLVER_INVOKE_ALIAS =
            Pattern.compile("resolver\\s*\\.\\s*invoke(?:Static)?\\s*\\(\\s*(\"[^\"]+\"|[A-Za-z_$][\\w$]*)");
    private static final Pattern WRITE_ALIAS_PATTERN =
            Pattern.compile("\\.(?:set|add|remove|delete|replace|clear)-|\\.(?:clear|replace)$");
    private static final Set<String> DIRECT_EDIT_MODE_BEGIN_ALLOWLIST =
            Set.of("EditorTimelineAccessCore", "NativePhysicsBakeBridge", "SceneDocumentAuthoringWriter");
    private static final Map<String, String> NON_TRANSACTIONAL_DISPATCH_WRITE_READBACK_SITES = Map.of(
            "EditorModelEditLevelAccess#cubism.editor-model.app-controller.set-edit-level",
            "currentLevel(",
            "EditorModelTargetVersionAccess#cubism.editor-model.model-source.set-target-version",
            "readTargetVersion(");
    private static final Pattern SIMPLE_IDENTIFIER = Pattern.compile("[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*");
    private static final Pattern RAW_INVOKE_EXPR = Pattern.compile("(?:[A-Za-z_$][\\w$]*\\.)*invoke(?:Static)?\\s*\\(");
    private static final Pattern CONTAINER_GETTER_EXPR = Pattern.compile(
            "(?:[A-Za-z_$][\\w$]*\\.)*(?:modelSource|readModelSource|sceneSource|document|container|getModelSource|getSceneSource|getRoot|getDocument)\\s*\\(");

    @Test
    void everyAuthoringWriteDeclaresExactlyOnePostcondition() throws IOException {
        final Map<String, Postcondition> sites = scanSites();
        final List<String> undeclared = new ArrayList<>();
        for (final Map.Entry<String, Postcondition> site : sites.entrySet()) {
            if (site.getValue() == Postcondition.UNDECLARED) undeclared.add(site.getKey());
        }
        assertEquals(List.of(), undeclared, "an authoring write must declare its postcondition explicitly");
    }

    @Test
    void admissionOnlySitesAreExactlyTheAllowlistedOnes() throws IOException {
        final Map<String, Postcondition> sites = scanSites();
        assertEquals(new TreeSet<>(ADMISSION_ONLY_SITES), new TreeSet<>(sitesOf(sites, Postcondition.ADMISSION_ONLY)));
        assertEquals(
                new TreeSet<>(ADMISSION_ONLY_OPERATION_IDS),
                new TreeSet<>(operationIdsOf(sites, Postcondition.ADMISSION_ONLY)));
        assertEquals(new TreeSet<>(READBACK_SITES), new TreeSet<>(sitesOf(sites, Postcondition.READBACK)));
    }

    @Test
    void admissionOnlyIsNeverTheDefaultOfAFreshWrite() throws IOException {
        final Map<String, Postcondition> sites = scanSites();
        assertTrue(sites.size() >= ADMISSION_ONLY_SITES.size() + READBACK_SITES.size());
        for (final String site : ADMISSION_ONLY_SITES) {
            assertEquals(
                    Postcondition.ADMISSION_ONLY,
                    sites.get(site),
                    site + " is allowlisted as admission-only but now declares another postcondition");
        }
    }

    @Test
    void everyVerifyAppliedPredicateIsNonVacuous() throws IOException {
        final List<String> violations = new ArrayList<>();
        for (final Path file : productionJavaFiles()) {
            final String source = Files.readString(file);
            if (!source.contains("EditorAuthoringWrite.of(")) continue;
            final Map<String, String> constants = constants(source);
            final String simpleName = file.getFileName().toString().replace(".java", "");
            final Matcher writer =
                    Pattern.compile("EditorAuthoringWrite\\s*\\.\\s*of\\s*\\(").matcher(source);
            while (writer.find()) {
                final String body = statement(source, writer.end());
                final String site = simpleName + "#" + operationId(simpleName, body, constants);
                final int verifyIdx = body.indexOf(".verifyApplied(");
                if (verifyIdx < 0) continue;
                final int openParen = body.indexOf('(', verifyIdx);
                final String predicateExpr =
                        extractBalancedContent(body, openParen).strip();
                final String error = vacuousPredicateReason(predicateExpr);
                if (error != null) {
                    violations.add(site + ": " + error + " -> " + collapseWhitespace(predicateExpr));
                }
            }
        }
        assertEquals(List.of(), violations, "vacuous .verifyApplied(...) predicates are forbidden");
    }

    @Test
    void everyTimelineWriteSuppliesNonVacuousPostcondition() throws IOException {
        final List<String> violations = new ArrayList<>();
        int scannedCalls = 0;
        for (final Path file : productionJavaFiles()) {
            final String source = Files.readString(file);
            if (!source.contains("EditorTimelineAccessCore")) continue;
            final String simpleName = file.getFileName().toString().replace(".java", "");
            if ("EditorTimelineAccessCore".equals(simpleName)) continue;

            final Matcher direct = TIMELINE_WRITE_CALL.matcher(source);
            while (direct.find()) {
                scannedCalls++;
                final int openParen = direct.end() - 1;
                final String argsText = extractBalancedContent(source, openParen);
                final List<String> args = splitTopLevelArguments(argsText);
                final int expectedMinArgs = "writeBatch".equals(direct.group(1)) ? 4 : 5;
                final int line = lineNumber(source, direct.start());
                final String site = simpleName + ":" + line + "#" + direct.group(1);
                if (args.size() < expectedMinArgs) {
                    violations.add(site + ": missing verifyApplied postcondition argument");
                    continue;
                }
                final String predicateExpr = args.get(args.size() - 1).strip();
                if ("verifyApplied".equals(predicateExpr)) {
                    // Forwarding helper parameter; callers of mutateSceneBasicData/mutateTrack are checked below.
                    continue;
                }
                final String error = vacuousPredicateReason(predicateExpr);
                if (error != null) {
                    violations.add(site + ": " + error + " -> " + collapseWhitespace(predicateExpr));
                }
            }

            final Matcher forwarded = TIMELINE_FORWARDING_CALL.matcher(source);
            while (forwarded.find()) {
                scannedCalls++;
                final int openParen = forwarded.end() - 1;
                final String argsText = extractBalancedContent(source, openParen);
                final List<String> args = splitTopLevelArguments(argsText);
                final int line = lineNumber(source, forwarded.start());
                final String site = simpleName + ":" + line + "#" + forwarded.group(1);
                if (args.size() < 3) {
                    violations.add(site + ": missing verifyApplied postcondition argument");
                    continue;
                }
                final String predicateExpr = args.get(args.size() - 1).strip();
                final String error = vacuousPredicateReason(predicateExpr);
                if (error != null) {
                    violations.add(site + ": " + error + " -> " + collapseWhitespace(predicateExpr));
                }
            }
        }
        assertTrue(scannedCalls >= 32, "expected to scan all timeline write calls, found " + scannedCalls);
        assertEquals(List.of(), violations, "timeline writes must supply non-vacuous postcondition predicates");
    }

    @Test
    void everyDirectEditModeBeginCallerIsAllowlistedAndVerifiesReadback() throws IOException {
        final Path javaRoot = repositoryRoot().resolve("runtime/src/main/java");
        final Map<Path, Set<String>> bundleBeginAccessors = new java.util.HashMap<>();
        for (final dev.turboism.mapping.verification.GeneratedCallSiteBundleRegistry.BundleDescriptor bundle :
                dev.turboism.mapping.verification.GeneratedCallSiteBundleRegistry.all()) {
            for (final dev.turboism.mapping.verification.GeneratedCallSiteBundleRegistry.EntryDescriptor entry :
                    bundle.entries()) {
                if ("cubism.editor-model.edit-mode-base.begin".equals(entry.alias())) {
                    final Path pkgDir = javaRoot.resolve(bundle.packageName().replace('.', '/'));
                    bundleBeginAccessors
                            .computeIfAbsent(pkgDir, ignored -> new TreeSet<>())
                            .add(entry.name());
                }
            }
        }
        final Set<String> callers = new TreeSet<>();
        final List<String> violations = new ArrayList<>();
        for (final Path file : productionJavaFiles()) {
            final String source = Files.readString(file);
            boolean invokesDirectEditModeBegin = source.contains("cubism.editor-model.edit-mode-base.begin");
            if (!invokesDirectEditModeBegin) {
                for (final String accessor : bundleBeginAccessors.getOrDefault(file.getParent(), Set.of())) {
                    if (Pattern.compile("\\." + Pattern.quote(accessor) + "\\(\\)\\s*\\.invoke\\s*\\(")
                            .matcher(source)
                            .find()) {
                        invokesDirectEditModeBegin = true;
                        break;
                    }
                }
            }
            if (!invokesDirectEditModeBegin) continue;
            final String simpleName = file.getFileName().toString().replace(".java", "");
            callers.add(simpleName);
            if ("EditorTimelineAccessCore".equals(simpleName)) {
                if (!source.contains("verifyApplied.getAsBoolean()")) {
                    violations.add(simpleName + ": missing verifyApplied.getAsBoolean() readback guard");
                }
            } else if ("NativePhysicsBakeBridge".equals(simpleName)) {
                if (!source.contains("verifyBackupScenePersisted(") || !source.contains("verifyBakedParameterRange(")) {
                    violations.add(simpleName
                            + ": missing backup-scene or baked-keyframe readback verification before commit");
                }
                if (source.contains("rawPoints instanceof Object[] array ? array.length : values.length")) {
                    violations.add(simpleName + ": silent fallback when ALIAS_SEQ_POINTS is not an array is forbidden");
                }
            } else if ("SceneDocumentAuthoringWriter".equals(simpleName)) {
                if (!source.contains("contribution.applied().getAsBoolean()")) {
                    violations.add(simpleName + ": missing contribution.applied().getAsBoolean() readback guard");
                }
            }
        }
        assertEquals(
                new TreeSet<>(DIRECT_EDIT_MODE_BEGIN_ALLOWLIST),
                callers,
                "only allowlisted classes may open native edit-mode-base.begin groups directly");
        assertEquals(List.of(), violations, "direct edit-mode-base.begin callers must verify native readbacks");
    }

    @Test
    void everyNonTransactionalDispatchWriteSiteIsAllowlistedAndVerifiesReadback() throws IOException {
        final Set<String> discoveredSites = new TreeSet<>();
        final List<String> violations = new ArrayList<>();
        final Path javaRoot = repositoryRoot().resolve("runtime/src/main/java");
        final Map<Path, Map<String, String>> packageCallSiteAliases = new java.util.HashMap<>();
        for (final dev.turboism.mapping.verification.GeneratedCallSiteBundleRegistry.BundleDescriptor bundle :
                dev.turboism.mapping.verification.GeneratedCallSiteBundleRegistry.all()) {
            final Path pkgDir = javaRoot.resolve(bundle.packageName().replace('.', '/'));
            final Map<String, String> map =
                    packageCallSiteAliases.computeIfAbsent(pkgDir, ignored -> new java.util.HashMap<>());
            for (final dev.turboism.mapping.verification.GeneratedCallSiteBundleRegistry.EntryDescriptor entry :
                    bundle.entries()) {
                map.put(entry.name(), entry.alias());
            }
        }
        final Pattern preboundInvoke = Pattern.compile("\\.(\\w+)\\(\\)\\s*\\.invoke(?:Static)?\\s*\\(");
        for (final Path file : productionJavaFiles()) {
            final String source = Files.readString(file);
            if (!source.contains("EditorHostThread.dispatch(")) continue;
            if (source.contains("EditorAuthoringWrite")
                    || source.contains("EditorTimelineAccessCore")
                    || source.contains("EditorUndoContribution")
                    || source.contains("context.write(")) {
                continue;
            }
            final String simpleName = file.getFileName().toString().replace(".java", "");
            final Map<String, String> constants = constants(source);
            final Map<String, String> callSiteAliases = packageCallSiteAliases.getOrDefault(file.getParent(), Map.of());
            final Matcher dispatch = DISPATCH_CALL.matcher(source);
            while (dispatch.find()) {
                final String dispatchBody = extractBalancedContent(source, dispatch.end() - 1);
                final Matcher invoke = RESOLVER_INVOKE_ALIAS.matcher(dispatchBody);
                while (invoke.find()) {
                    final String rawArg = invoke.group(1);
                    final String alias = rawArg.startsWith("\"")
                            ? rawArg.substring(1, rawArg.length() - 1)
                            : constants.getOrDefault(rawArg, "");
                    if (!alias.startsWith("cubism.editor-model.")
                            || !WRITE_ALIAS_PATTERN.matcher(alias).find()) {
                        continue;
                    }
                    final String site = simpleName + "#" + alias;
                    discoveredSites.add(site);
                    final String expectedReadbackToken = NON_TRANSACTIONAL_DISPATCH_WRITE_READBACK_SITES.get(site);
                    if (expectedReadbackToken != null) {
                        final String afterWrite = dispatchBody.substring(invoke.end());
                        if (!afterWrite.contains(expectedReadbackToken)
                                || !afterWrite.contains("IllegalStateException")) {
                            violations.add(site
                                    + ": dispatch closure must read back via "
                                    + expectedReadbackToken
                                    + " and throw IllegalStateException on mismatch");
                        }
                    }
                }
                final Matcher prebound = preboundInvoke.matcher(dispatchBody);
                while (prebound.find()) {
                    final String alias = callSiteAliases.getOrDefault(prebound.group(1), "");
                    if (!alias.startsWith("cubism.editor-model.")
                            || !WRITE_ALIAS_PATTERN.matcher(alias).find()) {
                        continue;
                    }
                    final String site = simpleName + "#" + alias;
                    discoveredSites.add(site);
                    final String expectedReadbackToken = NON_TRANSACTIONAL_DISPATCH_WRITE_READBACK_SITES.get(site);
                    if (expectedReadbackToken != null) {
                        final String afterWrite = dispatchBody.substring(prebound.end());
                        if (!afterWrite.contains(expectedReadbackToken)
                                || !afterWrite.contains("IllegalStateException")) {
                            violations.add(site
                                    + ": dispatch closure must read back via "
                                    + expectedReadbackToken
                                    + " and throw IllegalStateException on mismatch");
                        }
                    }
                }
            }
        }
        assertEquals(
                new TreeSet<>(NON_TRANSACTIONAL_DISPATCH_WRITE_READBACK_SITES.keySet()),
                discoveredSites,
                "unregistered non-transactional EditorHostThread.dispatch write alias detected");
        assertEquals(
                List.of(), violations, "allowlisted non-transactional dispatch writes must verify native readbacks");
    }

    @Test
    void vacuousPredicateDetectorRejectsConstantTrueAndTrivialNullChecks() {
        assertNotNull(vacuousPredicateReason("() -> true"));
        assertNotNull(vacuousPredicateReason("() -> Boolean.TRUE"));
        assertNotNull(vacuousPredicateReason("() -> { return true; }"));
        assertNotNull(vacuousPredicateReason("() -> resolver.invoke(\"cubism.editor-model.foo\", target) != null"));
        assertNotNull(vacuousPredicateReason("() -> modelSource != null"));
        assertNotNull(vacuousPredicateReason("() -> Objects.nonNull(container)"));
        assertNotNull(vacuousPredicateReason("() -> readModelSource(doc) != null"));

        assertNull(vacuousPredicateReason("() -> expected.equals(readValue())"));
        assertNull(vacuousPredicateReason("() -> findExtension(id) != null"));
        assertNull(vacuousPredicateReason("() -> containsTrack(core, rootTrack, created)"));
        assertNull(vacuousPredicateReason("verifyApplied"));
    }

    static String vacuousPredicateReason(final String rawExpr) {
        final String expr = stripOuterParens(stripComments(rawExpr).strip());
        if (expr.isEmpty()) {
            return "empty predicate expression";
        }
        if (!expr.contains("->")) {
            if ("true".equals(expr) || "Boolean.TRUE".equals(expr)) {
                return "constant-true predicate";
            }
            return null;
        }
        final int arrow = expr.indexOf("->");
        String body = stripOuterParens(expr.substring(arrow + 2).strip());
        if (body.startsWith("{") && body.endsWith("}")) {
            final String block = body.substring(1, body.length() - 1).strip();
            if (block.matches("return\\s+(?:true|Boolean\\.TRUE)\\s*;")) {
                return "constant-true block predicate";
            }
            if (block.startsWith("return ") && block.endsWith(";") && block.indexOf(';') == block.length() - 1) {
                body = stripOuterParens(
                        block.substring("return ".length(), block.length() - 1).strip());
            } else {
                // Multi-statement block: still reject if its only return is an unconditional constant true.
                if (Pattern.compile("\\breturn\\s+(?:true|Boolean\\.TRUE)\\s*;\\s*$")
                                .matcher(block)
                                .find()
                        && !block.contains("return false")
                        && !block.contains("if")) {
                    return "unconditional constant-true block predicate";
                }
                return null;
            }
        }
        if ("true".equals(body) || "Boolean.TRUE".equals(body) || "Boolean.valueOf(true)".equals(body)) {
            return "constant-true predicate";
        }
        final String nullCheckedTarget = extractSingleNullCheckTarget(body);
        if (nullCheckedTarget != null) {
            final String target = stripOuterParens(nullCheckedTarget.strip());
            if (SIMPLE_IDENTIFIER.matcher(target).matches()) {
                return "trivial null check on identifier/container";
            }
            if (RAW_INVOKE_EXPR.matcher(target).lookingAt()
                    || CONTAINER_GETTER_EXPR.matcher(target).lookingAt()) {
                return "trivial null check on raw host getter/container";
            }
        }
        return null;
    }

    private static String extractSingleNullCheckTarget(final String body) {
        if (body.contains("&&") || body.contains("||")) {
            return null;
        }
        if (body.endsWith("!= null")) {
            return body.substring(0, body.length() - "!= null".length()).strip();
        }
        if (body.startsWith("null !=")) {
            return body.substring("null !=".length()).strip();
        }
        if (body.startsWith("Objects.nonNull(") && body.endsWith(")")) {
            return body.substring("Objects.nonNull(".length(), body.length() - 1)
                    .strip();
        }
        return null;
    }

    private static String stripOuterParens(final String text) {
        String current = text.strip();
        while (current.startsWith("(") && current.endsWith(")")) {
            final String inner = extractBalancedContent(current, 0);
            if (inner.length() + 2 == current.length()) {
                current = inner.strip();
            } else {
                break;
            }
        }
        return current;
    }

    private static String stripComments(final String text) {
        return text.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\r\\n]*", " ");
    }

    private static String collapseWhitespace(final String text) {
        return text.replaceAll("\\s+", " ").strip();
    }

    private static int lineNumber(final String source, final int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < source.length(); i++) {
            if (source.charAt(i) == '\n') line++;
        }
        return line;
    }

    private static String extractBalancedContent(final String text, final int openParenIndex) {
        int depth = 0;
        boolean inString = false;
        boolean inChar = false;
        boolean escaped = false;
        for (int i = openParenIndex; i < text.length(); i++) {
            final char ch = text.charAt(i);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (inString) {
                if (ch == '\\') escaped = true;
                else if (ch == '"') inString = false;
                continue;
            }
            if (inChar) {
                if (ch == '\\') escaped = true;
                else if (ch == '\'') inChar = false;
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '\'') {
                inChar = true;
            } else if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                depth--;
                if (depth == 0) {
                    return text.substring(openParenIndex + 1, i);
                }
            }
        }
        throw new IllegalStateException("Unbalanced parenthesis near offset " + openParenIndex);
    }

    private static List<String> splitTopLevelArguments(final String argsText) {
        final List<String> args = new ArrayList<>();
        int parenDepth = 0;
        int braceDepth = 0;
        int bracketDepth = 0;
        boolean inString = false;
        boolean inChar = false;
        boolean escaped = false;
        int start = 0;
        for (int i = 0; i < argsText.length(); i++) {
            final char ch = argsText.charAt(i);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (inString) {
                if (ch == '\\') escaped = true;
                else if (ch == '"') inString = false;
                continue;
            }
            if (inChar) {
                if (ch == '\\') escaped = true;
                else if (ch == '\'') inChar = false;
                continue;
            }
            if (ch == '"') inString = true;
            else if (ch == '\'') inChar = true;
            else if (ch == '(') parenDepth++;
            else if (ch == ')') parenDepth--;
            else if (ch == '{') braceDepth++;
            else if (ch == '}') braceDepth--;
            else if (ch == '[') bracketDepth++;
            else if (ch == ']') bracketDepth--;
            else if (ch == ',' && parenDepth == 0 && braceDepth == 0 && bracketDepth == 0) {
                args.add(argsText.substring(start, i).strip());
                start = i + 1;
            }
        }
        final String last = argsText.substring(start).strip();
        if (!last.isEmpty()) {
            args.add(last);
        }
        return args;
    }

    private static List<String> sitesOf(final Map<String, Postcondition> sites, final Postcondition postcondition) {
        final List<String> values = new ArrayList<>();
        for (final Map.Entry<String, Postcondition> site : sites.entrySet()) {
            if (site.getValue() == postcondition) values.add(site.getKey());
        }
        return values;
    }

    private static List<String> operationIdsOf(
            final Map<String, Postcondition> sites, final Postcondition postcondition) {
        final Set<String> values = new TreeSet<>();
        for (final Map.Entry<String, Postcondition> site : sites.entrySet()) {
            if (site.getValue() == postcondition) values.add(operationId(site.getKey()));
        }
        return new ArrayList<>(values);
    }

    private static String operationId(final String site) {
        return site.substring(site.indexOf('#') + 1);
    }

    private static List<Path> productionJavaFiles() throws IOException {
        final Path sources = repositoryRoot().resolve("runtime/src/main/java");
        try (Stream<Path> paths = Files.walk(sources)) {
            return paths.filter(path -> path.toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }
    }

    /**
     * Reads every production {@code EditorAuthoringWrite.of(...)} building site and classifies the
     * postcondition it declares, resolving the operation identity through the declaring file's
     * {@code static final String} constants.
     */
    private static Map<String, Postcondition> scanSites() throws IOException {
        final Map<String, Postcondition> sites = new LinkedHashMap<>();
        for (final Path file : productionJavaFiles()) {
            final String source = Files.readString(file);
            if (!source.contains("EditorAuthoringWrite.of(")) continue;
            final Map<String, String> constants = constants(source);
            final String simpleName = file.getFileName().toString().replace(".java", "");
            final Matcher writer =
                    Pattern.compile("EditorAuthoringWrite\\s*\\.\\s*of\\s*\\(").matcher(source);
            while (writer.find()) {
                final String body = statement(source, writer.end());
                final String site = simpleName + "#" + operationId(simpleName, body, constants);
                sites.put(site, postcondition(body));
            }
        }
        return sites;
    }

    /** The builder chain of one write: everything up to and including {@code .build()}. */
    private static String statement(final String source, final int start) {
        final int end = source.indexOf(".build()", start);
        if (end < 0) {
            throw new IllegalStateException("Authoring write without .build() near offset " + start);
        }
        return source.substring(start, end);
    }

    private static String operationId(final String simpleName, final String body, final Map<String, String> constants) {
        final String firstArgument = firstArgument(body);
        if (firstArgument.startsWith("\"")) {
            return firstArgument.substring(1, firstArgument.length() - 1);
        }
        if (COMPUTED_OPERATION_ID_SITES.contains(simpleName + "#" + firstArgument)) return firstArgument;
        final String value = constants.get(firstArgument);
        if (value == null) {
            throw new IllegalStateException(
                    "Authoring write operation id constant is not a local String: " + firstArgument);
        }
        return value;
    }

    private static String firstArgument(final String body) {
        final int comma = body.indexOf(',');
        if (comma < 0) {
            throw new IllegalStateException("Authoring write without an operation id argument: " + body);
        }
        return body.substring(0, comma).strip();
    }

    private static Postcondition postcondition(final String body) {
        final boolean admissionOnly = body.contains(".admissionVerified()");
        final boolean readback = body.contains(".verifyApplied(");
        if (admissionOnly == readback) return Postcondition.UNDECLARED;
        return admissionOnly ? Postcondition.ADMISSION_ONLY : Postcondition.READBACK;
    }

    private static Map<String, String> constants(final String source) {
        final Map<String, String> values = new LinkedHashMap<>();
        final Matcher matcher = Pattern.compile("static\\s+final\\s+String\\s+(\\w+)\\s*=\\s*\"([^\"]*)\"")
                .matcher(source);
        while (matcher.find()) {
            values.put(matcher.group(1), matcher.group(2));
        }
        return values;
    }

    private static Path repositoryRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        while (current != null && !Files.isRegularFile(current.resolve("settings.gradle.kts"))) {
            current = current.getParent();
        }
        if (current == null) {
            throw new IllegalStateException("Cannot locate repository root from user.dir");
        }
        return current;
    }

    /** How one authoring write proves the mutation reached the native model. */
    private enum Postcondition {
        READBACK,
        ADMISSION_ONLY,
        UNDECLARED
    }
}
