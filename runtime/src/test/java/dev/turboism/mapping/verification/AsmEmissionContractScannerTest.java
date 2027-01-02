package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Unit tests for {@link AsmEmissionContractScanner} covering interprocedural helper parameter
 * propagation, {@code Target} record + {@code TargetClassTable} multi-version value domains,
 * pure-passthrough replay lambda filtering vs tampered lambda rejection, and generated bridge
 * class prefix filtering.
 */
final class AsmEmissionContractScannerTest {

    private static final String CONTRACT_ID = "sample-contract";
    private static final String BASE_PKG = "dev/turboism/adapter/cubism/testsample/";

    @TempDir
    Path tempDir;

    @Test
    void propagatesInterproceduralHelperArgumentsAndFlagsUnknownArgument() throws Exception {
        final String cls = BASE_PKG + "HelperPropagationEmitter";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, cls, null, "org/objectweb/asm/MethodVisitor", null);
        cw.visitSource("HelperPropagationEmitter.java", null);

        // Bind contract via BytecodeContractTable.load("sample-contract")
        emitContractBindingInit(cw, cls, CONTRACT_ID);

        // Caller method invoking private static helper emitHostCall(mv, owner, name, desc) with constants
        final MethodVisitor caller = cw.visitMethod(Opcodes.ACC_PUBLIC, "emit", "()V", null, null);
        caller.visitCode();
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitLdcInsn("com/live2d/cubism/HostAlpha");
        caller.visitLdcInsn("tick");
        caller.visitLdcInsn("()V");
        caller.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                cls,
                "emitHostCall",
                "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitLdcInsn("com/live2d/cubism/HostAlpha");
        caller.visitLdcInsn("flag");
        caller.visitLdcInsn("Z");
        caller.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                cls,
                "emitHostField",
                "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        caller.visitInsn(Opcodes.RETURN);
        caller.visitMaxs(0, 0);
        caller.visitEnd();

        // Public method passing an unknown parameter into a private helper -> must remain unresolvable
        final MethodVisitor dynamicCaller =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "emitDynamic", "(Ljava/lang/String;)V", null, null);
        dynamicCaller.visitCode();
        dynamicCaller.visitVarInsn(Opcodes.ALOAD, 0);
        dynamicCaller.visitLdcInsn("com/live2d/cubism/HostAlpha");
        dynamicCaller.visitVarInsn(Opcodes.ALOAD, 1);
        dynamicCaller.visitLdcInsn("()V");
        dynamicCaller.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                cls,
                "emitDynamicHelper",
                "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        dynamicCaller.visitInsn(Opcodes.RETURN);
        dynamicCaller.visitMaxs(0, 0);
        dynamicCaller.visitEnd();

        // Private helper: emitHostCall
        final MethodVisitor helper = cw.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                "emitHostCall",
                "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                null,
                null);
        helper.visitCode();
        helper.visitVarInsn(Opcodes.ALOAD, 0);
        helper.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        helper.visitVarInsn(Opcodes.ALOAD, 1);
        helper.visitVarInsn(Opcodes.ALOAD, 2);
        helper.visitVarInsn(Opcodes.ALOAD, 3);
        helper.visitInsn(Opcodes.ICONST_0);
        helper.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        helper.visitInsn(Opcodes.RETURN);
        helper.visitMaxs(0, 0);
        helper.visitEnd();

        // Private helper: emitHostField
        final MethodVisitor fieldHelper = cw.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                "emitHostField",
                "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                null,
                null);
        fieldHelper.visitCode();
        fieldHelper.visitVarInsn(Opcodes.ALOAD, 0);
        fieldHelper.visitIntInsn(Opcodes.SIPUSH, Opcodes.GETFIELD);
        fieldHelper.visitVarInsn(Opcodes.ALOAD, 1);
        fieldHelper.visitVarInsn(Opcodes.ALOAD, 2);
        fieldHelper.visitVarInsn(Opcodes.ALOAD, 3);
        fieldHelper.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        fieldHelper.visitInsn(Opcodes.RETURN);
        fieldHelper.visitMaxs(0, 0);
        fieldHelper.visitEnd();

        // Private helper called with unknown name -> should stay unresolvable
        final MethodVisitor dynHelper = cw.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                "emitDynamicHelper",
                "(Lorg/objectweb/asm/MethodVisitor;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                null,
                null);
        dynHelper.visitCode();
        dynHelper.visitVarInsn(Opcodes.ALOAD, 0);
        dynHelper.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        dynHelper.visitVarInsn(Opcodes.ALOAD, 1);
        dynHelper.visitVarInsn(Opcodes.ALOAD, 2);
        dynHelper.visitVarInsn(Opcodes.ALOAD, 3);
        dynHelper.visitInsn(Opcodes.ICONST_0);
        dynHelper.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        dynHelper.visitInsn(Opcodes.RETURN);
        dynHelper.visitMaxs(0, 0);
        dynHelper.visitEnd();

        cw.visitEnd();
        writeClass(cls, cw.toByteArray());

        final var declarations = Map.of(
                CONTRACT_ID,
                new AsmEmissionContractScanner.ContractMemberDeclarations(
                        Set.of("com/live2d/cubism/HostAlpha.tick()V"), Set.of("com/live2d/cubism/HostAlpha.flag:Z")));
        final var report = AsmEmissionContractScanner.scan(
                tempDir, Set.of(), Map.of(), Set.of(CONTRACT_ID), declarations, BytecodeContractTable.DEFAULT_RESOLVER);

        assertEquals(1, report.resolvedHostCallees());
        assertEquals(1, report.resolvedHostFields());
        assertTrue(
                report.undeclaredEmittedCallees().isEmpty(),
                report.undeclaredEmittedCallees().toString());
        assertTrue(
                report.undeclaredEmittedFields().isEmpty(),
                report.undeclaredEmittedFields().toString());
        assertEquals(
                1,
                report.unresolvableEmittedMembers().size(),
                report.unresolvableEmittedMembers().toString());
        assertTrue(
                report.unresolvableEmittedMembers()
                        .iterator()
                        .next()
                        .contains("owner=com/live2d/cubism/HostAlpha name=? desc=()V"),
                report.unresolvableEmittedMembers().toString());
    }

    @Test
    void expandsTargetRecordAndTargetClassTableAcrossMultipleVersionsWithCorrelatedTuples() throws Exception {
        final String targetCls = BASE_PKG + "SampleTarget";
        final String emitterCls = BASE_PKG + "TargetRecordEmitter";

        // Synthetic Target record class holding (owner, methodName) populated from TargetClassTable.value(...)
        final ClassWriter tcw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        tcw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, targetCls, null, "java/lang/Record", null);
        tcw.visitSource("TargetRecordEmitter.java", null);
        tcw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "owner", "Ljava/lang/String;", null, null)
                .visitEnd();
        tcw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "methodName", "Ljava/lang/String;", null, null)
                .visitEnd();

        final MethodVisitor tInit =
                tcw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;Ljava/lang/String;)V", null, null);
        tInit.visitCode();
        tInit.visitVarInsn(Opcodes.ALOAD, 0);
        tInit.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Record", "<init>", "()V", false);
        tInit.visitVarInsn(Opcodes.ALOAD, 0);
        tInit.visitVarInsn(Opcodes.ALOAD, 1);
        tInit.visitFieldInsn(Opcodes.PUTFIELD, targetCls, "owner", "Ljava/lang/String;");
        tInit.visitVarInsn(Opcodes.ALOAD, 0);
        tInit.visitVarInsn(Opcodes.ALOAD, 2);
        tInit.visitFieldInsn(Opcodes.PUTFIELD, targetCls, "methodName", "Ljava/lang/String;");
        tInit.visitInsn(Opcodes.RETURN);
        tInit.visitMaxs(0, 0);
        tInit.visitEnd();

        emitStringGetter(tcw, targetCls, "owner", "owner");
        emitStringGetter(tcw, targetCls, "methodName", "methodName");

        // Factory: forVersion(String version) -> new SampleTarget(TargetClassTable.value("sample-tbl", v, "owner"),
        //                                                         TargetClassTable.value("sample-tbl", v, "method"))
        final MethodVisitor factory = tcw.visitMethod(
                Opcodes.ACC_STATIC, "forVersion", "(Ljava/lang/String;)L" + targetCls + ";", null, null);
        factory.visitCode();
        factory.visitTypeInsn(Opcodes.NEW, targetCls);
        factory.visitInsn(Opcodes.DUP);
        factory.visitLdcInsn("sample-tbl");
        factory.visitVarInsn(Opcodes.ALOAD, 0);
        factory.visitLdcInsn("owner");
        factory.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/adapter/cubism/weaving/TargetClassTable",
                "value",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);
        factory.visitLdcInsn("sample-tbl");
        factory.visitVarInsn(Opcodes.ALOAD, 0);
        factory.visitLdcInsn("method");
        factory.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/adapter/cubism/weaving/TargetClassTable",
                "value",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);
        factory.visitMethodInsn(
                Opcodes.INVOKESPECIAL, targetCls, "<init>", "(Ljava/lang/String;Ljava/lang/String;)V", false);
        factory.visitInsn(Opcodes.ARETURN);
        factory.visitMaxs(0, 0);
        factory.visitEnd();
        tcw.visitEnd();
        writeClass(targetCls, tcw.toByteArray());

        // Emitter calling target.owner() and target.methodName()
        final ClassWriter ecw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        ecw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, emitterCls, null, "org/objectweb/asm/MethodVisitor", null);
        ecw.visitSource("TargetRecordEmitter.java", null);
        ecw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "target", "L" + targetCls + ";", null, null)
                .visitEnd();
        emitContractBindingInit(ecw, emitterCls, CONTRACT_ID);

        final MethodVisitor emit = ecw.visitMethod(Opcodes.ACC_PUBLIC, "emit", "()V", null, null);
        emit.visitCode();
        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitFieldInsn(Opcodes.GETFIELD, emitterCls, "target", "L" + targetCls + ";");
        emit.visitMethodInsn(Opcodes.INVOKEVIRTUAL, targetCls, "owner", "()Ljava/lang/String;", false);
        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitFieldInsn(Opcodes.GETFIELD, emitterCls, "target", "L" + targetCls + ";");
        emit.visitMethodInsn(Opcodes.INVOKEVIRTUAL, targetCls, "methodName", "()Ljava/lang/String;", false);
        emit.visitLdcInsn("()V");
        emit.visitInsn(Opcodes.ICONST_0);
        emit.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        emit.visitInsn(Opcodes.RETURN);
        emit.visitMaxs(0, 0);
        emit.visitEnd();
        ecw.visitEnd();
        writeClass(emitterCls, ecw.toByteArray());

        // Custom resolver returning distinct (owner, method) per version:
        // 5.0.00 -> (com/live2d/cubism/OldHost, a)
        // 5.3.00 -> (com/live2d/cubism/NewHost, b)
        // Because they are version-correlated, cross pairs (OldHost.b, NewHost.a) MUST NOT be generated!
        final BytecodeContractTable.ReferenceResolver resolver = new BytecodeContractTable.ReferenceResolver() {
            @Override
            public Optional<String> resolveCatalogClass(final String alias, final String cubismVersion) {
                return Optional.empty();
            }

            @Override
            public Optional<String> resolveTargetTableValue(
                    final String tableId, final String cubismVersion, final String key) {
                if (!"sample-tbl".equals(tableId)) {
                    return Optional.empty();
                }
                if ("5.0.00".equals(cubismVersion)) {
                    return "owner".equals(key) ? Optional.of("com/live2d/cubism/OldHost") : Optional.of("a");
                }
                if ("5.3.00".equals(cubismVersion)) {
                    return "owner".equals(key) ? Optional.of("com/live2d/cubism/NewHost") : Optional.of("b");
                }
                return Optional.empty();
            }

            @Override
            public List<String> reviewedVersions() {
                return List.of("5.0.00", "5.3.00");
            }
        };

        final var declarations = Map.of(
                CONTRACT_ID,
                new AsmEmissionContractScanner.ContractMemberDeclarations(
                        Set.of("com/live2d/cubism/OldHost.a()V", "com/live2d/cubism/NewHost.b()V"), Set.of()));
        final var report = AsmEmissionContractScanner.scan(
                tempDir, Set.of(), Map.of(), Set.of(CONTRACT_ID), declarations, resolver);

        assertEquals(2, report.resolvedHostCallees());
        assertTrue(
                report.undeclaredEmittedCallees().isEmpty(),
                report.undeclaredEmittedCallees().toString());
        assertTrue(
                report.unresolvableEmittedMembers().isEmpty(),
                report.unresolvableEmittedMembers().toString());
    }

    @Test
    void exemptsPurePassthroughReplayLambdaAndRejectsTamperedLambda() throws Exception {
        final String cls = BASE_PKG + "ReplayLambdaVisitor";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, cls, null, "org/objectweb/asm/MethodVisitor", null);
        cw.visitSource("ReplayLambdaVisitor.java", null);
        emitContractBindingInit(cw, cls, CONTRACT_ID);

        // 1. Pure passthrough lambda$visitMethodInsn$0(int, String, String, String, boolean) ->
        // super.visitMethodInsn(...)
        final MethodVisitor pureMethodLambda = cw.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC,
                "lambda$visitMethodInsn$0",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                null,
                null);
        pureMethodLambda.visitCode();
        pureMethodLambda.visitVarInsn(Opcodes.ALOAD, 0);
        pureMethodLambda.visitVarInsn(Opcodes.ILOAD, 1);
        pureMethodLambda.visitVarInsn(Opcodes.ALOAD, 2);
        pureMethodLambda.visitVarInsn(Opcodes.ALOAD, 3);
        pureMethodLambda.visitVarInsn(Opcodes.ALOAD, 4);
        pureMethodLambda.visitVarInsn(Opcodes.ILOAD, 5);
        pureMethodLambda.visitMethodInsn(
                Opcodes.INVOKESPECIAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        pureMethodLambda.visitInsn(Opcodes.RETURN);
        pureMethodLambda.visitMaxs(0, 0);
        pureMethodLambda.visitEnd();

        // 2. Pure passthrough lambda$visitFieldInsn$1(int, String, String, String) -> super.visitFieldInsn(...)
        final MethodVisitor pureFieldLambda = cw.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC,
                "lambda$visitFieldInsn$1",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                null,
                null);
        pureFieldLambda.visitCode();
        pureFieldLambda.visitVarInsn(Opcodes.ALOAD, 0);
        pureFieldLambda.visitVarInsn(Opcodes.ILOAD, 1);
        pureFieldLambda.visitVarInsn(Opcodes.ALOAD, 2);
        pureFieldLambda.visitVarInsn(Opcodes.ALOAD, 3);
        pureFieldLambda.visitVarInsn(Opcodes.ALOAD, 4);
        pureFieldLambda.visitMethodInsn(
                Opcodes.INVOKESPECIAL,
                "org/objectweb/asm/MethodVisitor",
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        pureFieldLambda.visitInsn(Opcodes.RETURN);
        pureFieldLambda.visitMaxs(0, 0);
        pureFieldLambda.visitEnd();

        // 3. Tampered lambda$visitMethodInsn$2 injecting a constant host owner/name -> MUST NOT be exempted!
        final MethodVisitor tamperedLambda = cw.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC,
                "lambda$visitMethodInsn$2",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                null,
                null);
        tamperedLambda.visitCode();
        tamperedLambda.visitVarInsn(Opcodes.ALOAD, 0);
        tamperedLambda.visitVarInsn(Opcodes.ILOAD, 1);
        tamperedLambda.visitLdcInsn("com/live2d/cubism/TamperedHost");
        tamperedLambda.visitLdcInsn("injected");
        tamperedLambda.visitLdcInsn("()V");
        tamperedLambda.visitInsn(Opcodes.ICONST_0);
        tamperedLambda.visitMethodInsn(
                Opcodes.INVOKESPECIAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        tamperedLambda.visitInsn(Opcodes.RETURN);
        tamperedLambda.visitMaxs(0, 0);
        tamperedLambda.visitEnd();

        cw.visitEnd();
        writeClass(cls, cw.toByteArray());

        final var declarations = Map.of(CONTRACT_ID, AsmEmissionContractScanner.ContractMemberDeclarations.EMPTY);
        final var report = AsmEmissionContractScanner.scan(
                tempDir, Set.of(), Map.of(), Set.of(CONTRACT_ID), declarations, BytecodeContractTable.DEFAULT_RESOLVER);

        // Pure passthrough lambdas produce 0 unresolvable and 0 undeclared entries.
        assertTrue(
                report.unresolvableEmittedMembers().isEmpty(),
                report.unresolvableEmittedMembers().toString());
        // Tampered lambda is scanned and caught as an undeclared host callee!
        assertEquals(1, report.resolvedHostCallees());
        assertEquals(
                1,
                report.undeclaredEmittedCallees().size(),
                report.undeclaredEmittedCallees().toString());
        assertTrue(
                report.undeclaredEmittedCallees()
                        .iterator()
                        .next()
                        .contains("com/live2d/cubism/TamperedHost.injected()V"),
                report.undeclaredEmittedCallees().toString());
    }

    @Test
    void filtersGeneratedTurboismBridgeClassPrefixAndHiddenClassOwner() throws Exception {
        final String cls = BASE_PKG + "GeneratedBridgeEmitter";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, cls, null, "org/objectweb/asm/MethodVisitor", null);
        cw.visitSource("GeneratedBridgeEmitter.java", null);
        emitContractBindingInit(cw, cls, CONTRACT_ID);

        // Self-call on dynamically generated "dev/turboism/adapter/cubism/GeneratedBridge$" + suffix
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "emitBridge", "(I)V", null, null);
        mv.visitCode();
        // String owner = "dev/turboism/adapter/cubism/GeneratedBridge$" + arg1 via StringConcatFactory
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitInvokeDynamicInsn(
                "makeConcatWithConstants",
                "(I)Ljava/lang/String;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "java/lang/invoke/StringConcatFactory",
                        "makeConcatWithConstants",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/invoke/CallSite;",
                        false),
                "dev/turboism/adapter/cubism/GeneratedBridge$\u0001");
        mv.visitVarInsn(Opcodes.ASTORE, 2);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKESTATIC);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitLdcInsn("fastInvoke");
        mv.visitLdcInsn("()V");
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);

        // Also test HostAccessorFactory.hiddenClassName(...) owner filtering
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitIntInsn(Opcodes.SIPUSH, Opcodes.GETFIELD);
        mv.visitLdcInsn(Type.getObjectType(cls));
        mv.visitLdcInsn("Bridge");
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/core/reflect/HostAccessorFactory",
                "hiddenClassName",
                "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/String;",
                false);
        mv.visitLdcInsn("cached");
        mv.visitLdcInsn("I");
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);

        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        writeClass(cls, cw.toByteArray());

        final var declarations = Map.of(CONTRACT_ID, AsmEmissionContractScanner.ContractMemberDeclarations.EMPTY);
        final var report = AsmEmissionContractScanner.scan(
                tempDir, Set.of(), Map.of(), Set.of(CONTRACT_ID), declarations, BytecodeContractTable.DEFAULT_RESOLVER);

        assertEquals(0, report.resolvedHostCallees());
        assertEquals(0, report.resolvedHostFields());
        assertTrue(
                report.unresolvableEmittedMembers().isEmpty(),
                report.unresolvableEmittedMembers().toString());
        assertTrue(
                report.undeclaredEmittedCallees().isEmpty(),
                report.undeclaredEmittedCallees().toString());
        assertTrue(
                report.undeclaredEmittedFields().isEmpty(),
                report.undeclaredEmittedFields().toString());
    }

    @Test
    void baselineValueUsesOldestReviewedVersionAndUniqueValueRequiresSingleDistinctValue() throws Exception {
        final String cls = "dev/turboism/adapter/cubism/optimization/test/TableValueSemanticsVisitor";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, cls, null, "org/objectweb/asm/MethodVisitor", null);
        emitContractBindingInit(cw, cls, CONTRACT_ID);

        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "emit", "()V", null, null);
        mv.visitCode();
        // baselineValue must resolve to the oldest reviewed version ("com/live2d/OldestOwner"), not the latest.
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        mv.visitLdcInsn("synthetic-table");
        mv.visitLdcInsn("driftingOwner");
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/adapter/cubism/weaving/TargetClassTable",
                "baselineValue",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);
        mv.visitLdcInsn("baselineCall");
        mv.visitLdcInsn("()V");
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);

        // uniqueValue with one distinct non-null value across a subset of versions resolves cleanly.
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        mv.visitLdcInsn("synthetic-table");
        mv.visitLdcInsn("singleSubsetOwner");
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/adapter/cubism/weaving/TargetClassTable",
                "uniqueValue",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);
        mv.visitLdcInsn("uniqueCall");
        mv.visitLdcInsn("()V");
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);

        // uniqueValue with conflicting values across versions must fail closed to UNKNOWN (unresolvable).
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        mv.visitLdcInsn("synthetic-table");
        mv.visitLdcInsn("driftingOwner");
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/adapter/cubism/weaving/TargetClassTable",
                "uniqueValue",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);
        mv.visitLdcInsn("ambiguousUniqueCall");
        mv.visitLdcInsn("()V");
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);

        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        writeClass(cls, cw.toByteArray());

        final BytecodeContractTable.ReferenceResolver resolver = new BytecodeContractTable.ReferenceResolver() {
            @Override
            public Optional<String> resolveCatalogClass(final String alias, final String version) {
                return Optional.empty();
            }

            @Override
            public Optional<String> resolveTargetTableValue(
                    final String tableId, final String version, final String key) {
                if (!"synthetic-table".equals(tableId)) {
                    return Optional.empty();
                }
                if ("driftingOwner".equals(key)) {
                    return Optional.of("5.0.00".equals(version) ? "com/live2d/OldestOwner" : "com/live2d/NewestOwner");
                }
                if ("singleSubsetOwner".equals(key)) {
                    return "5.3.05".equals(version) ? Optional.of("com/live2d/SubsetOwner") : Optional.empty();
                }
                return Optional.empty();
            }

            @Override
            public List<String> reviewedVersions() {
                return List.of("5.0.00", "5.3.05");
            }
        };

        final var declarations = Map.of(
                CONTRACT_ID,
                new AsmEmissionContractScanner.ContractMemberDeclarations(
                        Set.of("com/live2d/OldestOwner.baselineCall()V", "com/live2d/SubsetOwner.uniqueCall()V"),
                        Set.of()));

        final var report = AsmEmissionContractScanner.scan(
                tempDir, Set.of(), Map.of(), Set.of(CONTRACT_ID), declarations, resolver);

        assertEquals(2, report.resolvedHostCallees());
        assertTrue(
                report.undeclaredEmittedCallees().isEmpty(),
                report.undeclaredEmittedCallees().toString());
        assertEquals(
                1,
                report.unresolvableEmittedMembers().size(),
                report.unresolvableEmittedMembers().toString());
        assertTrue(
                report.unresolvableEmittedMembers().iterator().next().contains("ambiguousUniqueCall"),
                report.unresolvableEmittedMembers().toString());
    }

    @Test
    void allowsExactInstructionReplayBufferPassthroughAndRejectsForgedRecordCalls() throws Exception {
        final String replayBufferOwner = "dev/turboism/adapter/cubism/optimization/InstructionReplayBuffer";
        final String entryDesc = "Ldev/turboism/adapter/cubism/optimization/InstructionReplayBuffer$Entry;";
        final String recordMethodDesc = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)" + entryDesc;
        final String recordFieldDesc = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)" + entryDesc;

        // 1. Valid passthrough visitor: forwards exact incoming visitMethodInsn/visitFieldInsn args.
        final String validCls = BASE_PKG + "ValidReplayBufferVisitor";
        final ClassWriter validCw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        validCw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, validCls, null, "org/objectweb/asm/MethodVisitor", null);
        validCw.visitSource("ValidReplayBufferVisitor.java", null);
        validCw.visitField(Opcodes.ACC_PRIVATE, "buf", "L" + replayBufferOwner + ";", null, null)
                .visitEnd();
        emitContractBindingInit(validCw, validCls, CONTRACT_ID);

        final MethodVisitor vmi = validCw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                null,
                null);
        vmi.visitCode();
        vmi.visitVarInsn(Opcodes.ALOAD, 0);
        vmi.visitFieldInsn(Opcodes.GETFIELD, validCls, "buf", "L" + replayBufferOwner + ";");
        vmi.visitVarInsn(Opcodes.ILOAD, 1);
        vmi.visitVarInsn(Opcodes.ALOAD, 2);
        vmi.visitVarInsn(Opcodes.ALOAD, 3);
        vmi.visitVarInsn(Opcodes.ALOAD, 4);
        vmi.visitVarInsn(Opcodes.ILOAD, 5);
        vmi.visitMethodInsn(Opcodes.INVOKEVIRTUAL, replayBufferOwner, "recordMethodInsn", recordMethodDesc, false);
        vmi.visitInsn(Opcodes.POP);
        vmi.visitInsn(Opcodes.RETURN);
        vmi.visitMaxs(0, 0);
        vmi.visitEnd();

        final MethodVisitor vfi = validCw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                null,
                null);
        vfi.visitCode();
        vfi.visitVarInsn(Opcodes.ALOAD, 0);
        vfi.visitFieldInsn(Opcodes.GETFIELD, validCls, "buf", "L" + replayBufferOwner + ";");
        vfi.visitVarInsn(Opcodes.ILOAD, 1);
        vfi.visitVarInsn(Opcodes.ALOAD, 2);
        vfi.visitVarInsn(Opcodes.ALOAD, 3);
        vfi.visitVarInsn(Opcodes.ALOAD, 4);
        vfi.visitMethodInsn(Opcodes.INVOKEVIRTUAL, replayBufferOwner, "recordFieldInsn", recordFieldDesc, false);
        vfi.visitInsn(Opcodes.POP);
        vfi.visitInsn(Opcodes.RETURN);
        vfi.visitMaxs(0, 0);
        vfi.visitEnd();
        validCw.visitEnd();
        writeClass(validCls, validCw.toByteArray());

        // 2. Forged visitor: (a) injects a constant host method outside visitMethodInsn, and
        //    (b) mutates the owner inside visitMethodInsn before calling recordMethodInsn.
        final String forgedCls = BASE_PKG + "ForgedReplayBufferVisitor";
        final ClassWriter forgedCw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        forgedCw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, forgedCls, null, "org/objectweb/asm/MethodVisitor", null);
        forgedCw.visitSource("ForgedReplayBufferVisitor.java", null);
        forgedCw.visitField(Opcodes.ACC_PRIVATE, "buf", "L" + replayBufferOwner + ";", null, null)
                .visitEnd();
        emitContractBindingInit(forgedCw, forgedCls, CONTRACT_ID);

        final MethodVisitor inject = forgedCw.visitMethod(Opcodes.ACC_PUBLIC, "inject", "()V", null, null);
        inject.visitCode();
        inject.visitVarInsn(Opcodes.ALOAD, 0);
        inject.visitFieldInsn(Opcodes.GETFIELD, forgedCls, "buf", "L" + replayBufferOwner + ";");
        inject.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        inject.visitLdcInsn("com/live2d/cubism/ForgedHost");
        inject.visitLdcInsn("sneak");
        inject.visitLdcInsn("()V");
        inject.visitInsn(Opcodes.ICONST_0);
        inject.visitMethodInsn(Opcodes.INVOKEVIRTUAL, replayBufferOwner, "recordMethodInsn", recordMethodDesc, false);
        inject.visitInsn(Opcodes.POP);
        inject.visitInsn(Opcodes.RETURN);
        inject.visitMaxs(0, 0);
        inject.visitEnd();

        final MethodVisitor tamperedVmi = forgedCw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                null,
                null);
        tamperedVmi.visitCode();
        tamperedVmi.visitVarInsn(Opcodes.ALOAD, 0);
        tamperedVmi.visitFieldInsn(Opcodes.GETFIELD, forgedCls, "buf", "L" + replayBufferOwner + ";");
        tamperedVmi.visitVarInsn(Opcodes.ILOAD, 1);
        tamperedVmi.visitVarInsn(Opcodes.ALOAD, 2);
        tamperedVmi.visitLdcInsn("tamperedName");
        tamperedVmi.visitVarInsn(Opcodes.ALOAD, 4);
        tamperedVmi.visitVarInsn(Opcodes.ILOAD, 5);
        tamperedVmi.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, replayBufferOwner, "recordMethodInsn", recordMethodDesc, false);
        tamperedVmi.visitInsn(Opcodes.POP);
        tamperedVmi.visitInsn(Opcodes.RETURN);
        tamperedVmi.visitMaxs(0, 0);
        tamperedVmi.visitEnd();
        forgedCw.visitEnd();
        writeClass(forgedCls, forgedCw.toByteArray());

        final var declarations = Map.of(CONTRACT_ID, AsmEmissionContractScanner.ContractMemberDeclarations.EMPTY);
        final var report = AsmEmissionContractScanner.scan(
                tempDir, Set.of(), Map.of(), Set.of(CONTRACT_ID), declarations, BytecodeContractTable.DEFAULT_RESOLVER);

        // ValidReplayBufferVisitor must produce zero undeclared/unresolvable findings.
        assertTrue(
                report.undeclaredEmittedCallees().stream().noneMatch(s -> s.contains("ValidReplayBufferVisitor")),
                report.undeclaredEmittedCallees().toString());
        assertTrue(
                report.unresolvableEmittedMembers().stream().noneMatch(s -> s.contains("ValidReplayBufferVisitor")),
                report.unresolvableEmittedMembers().toString());
        // Forged constant call is caught as an undeclared host callee.
        assertEquals(
                1,
                report.undeclaredEmittedCallees().size(),
                report.undeclaredEmittedCallees().toString());
        assertTrue(
                report.undeclaredEmittedCallees().iterator().next().contains("com/live2d/cubism/ForgedHost.sneak()V"),
                report.undeclaredEmittedCallees().toString());
        // Tampered visitMethodInsn passthrough is caught as unresolvable.
        assertEquals(
                1,
                report.unresolvableEmittedMembers().size(),
                report.unresolvableEmittedMembers().toString());
        assertTrue(
                report.unresolvableEmittedMembers().iterator().next().contains("tamperedName"),
                report.unresolvableEmittedMembers().toString());
    }

    @Test
    void resolvesVerifiedMemberResolverSelectorsAcrossVersionsAndFlagsUnknownAlias() throws Exception {
        final String cls = BASE_PKG + "VerifiedSelectorEmitter";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, cls, null, "org/objectweb/asm/MethodVisitor", null);
        cw.visitSource("VerifiedSelectorEmitter.java", null);

        emitContractBindingInit(cw, cls, CONTRACT_ID);

        // Emit GETFIELD using VerifiedMemberResolver.verifiedSelector(MANAGER_RECORDING_ENABLED_ALIAS)
        // routed through Requirements.text(...)
        final MethodVisitor resolvedMethod = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "emitVerifiedField",
                "(Ldev/turboism/mapping/verification/resolver/VerifiedMemberResolver;)V",
                null,
                null);
        resolvedMethod.visitCode();
        resolvedMethod.visitVarInsn(Opcodes.ALOAD, 1);
        resolvedMethod.visitLdcInsn(EditorSwingHistorySliceLoader.MANAGER_RECORDING_ENABLED_ALIAS);
        resolvedMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "dev/turboism/mapping/verification/resolver/VerifiedMemberResolver",
                "verifiedSelector",
                "(Ljava/lang/String;)Ldev/turboism/mapping/verification/contract/StaticSelector;",
                false);
        resolvedMethod.visitVarInsn(Opcodes.ASTORE, 2);

        resolvedMethod.visitVarInsn(Opcodes.ALOAD, 0);
        resolvedMethod.visitIntInsn(Opcodes.SIPUSH, Opcodes.GETFIELD);

        resolvedMethod.visitVarInsn(Opcodes.ALOAD, 2);
        resolvedMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "dev/turboism/mapping/verification/contract/StaticSelector",
                "ownerInternalName",
                "()Ljava/lang/String;",
                false);
        resolvedMethod.visitLdcInsn("owner");
        resolvedMethod.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/internal/Requirements",
                "text",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);

        resolvedMethod.visitVarInsn(Opcodes.ALOAD, 2);
        resolvedMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "dev/turboism/mapping/verification/contract/StaticSelector",
                "memberName",
                "()Ljava/lang/String;",
                false);
        resolvedMethod.visitLdcInsn("name");
        resolvedMethod.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/internal/Requirements",
                "text",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);

        resolvedMethod.visitVarInsn(Opcodes.ALOAD, 2);
        resolvedMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "dev/turboism/mapping/verification/contract/StaticSelector",
                "descriptor",
                "()Ljava/lang/String;",
                false);
        resolvedMethod.visitLdcInsn("desc");
        resolvedMethod.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/internal/Requirements",
                "text",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);

        resolvedMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        resolvedMethod.visitInsn(Opcodes.RETURN);
        resolvedMethod.visitMaxs(0, 0);
        resolvedMethod.visitEnd();

        // Unknown alias must remain unresolvable
        final MethodVisitor unknownMethod = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "emitUnknownAliasField",
                "(Ldev/turboism/mapping/verification/resolver/VerifiedMemberResolver;)V",
                null,
                null);
        unknownMethod.visitCode();
        unknownMethod.visitVarInsn(Opcodes.ALOAD, 1);
        unknownMethod.visitLdcInsn("cubism.editor-swing-history.manager.doesNotExist");
        unknownMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "dev/turboism/mapping/verification/resolver/VerifiedMemberResolver",
                "verifiedSelector",
                "(Ljava/lang/String;)Ldev/turboism/mapping/verification/contract/StaticSelector;",
                false);
        unknownMethod.visitVarInsn(Opcodes.ASTORE, 2);

        unknownMethod.visitVarInsn(Opcodes.ALOAD, 0);
        unknownMethod.visitIntInsn(Opcodes.SIPUSH, Opcodes.GETFIELD);
        unknownMethod.visitVarInsn(Opcodes.ALOAD, 2);
        unknownMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "dev/turboism/mapping/verification/contract/StaticSelector",
                "ownerInternalName",
                "()Ljava/lang/String;",
                false);
        unknownMethod.visitVarInsn(Opcodes.ALOAD, 2);
        unknownMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "dev/turboism/mapping/verification/contract/StaticSelector",
                "memberName",
                "()Ljava/lang/String;",
                false);
        unknownMethod.visitVarInsn(Opcodes.ALOAD, 2);
        unknownMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "dev/turboism/mapping/verification/contract/StaticSelector",
                "descriptor",
                "()Ljava/lang/String;",
                false);
        unknownMethod.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        unknownMethod.visitInsn(Opcodes.RETURN);
        unknownMethod.visitMaxs(0, 0);
        unknownMethod.visitEnd();

        cw.visitEnd();
        writeClass(cls, cw.toByteArray());

        final var declarations = Map.of(
                CONTRACT_ID,
                new AsmEmissionContractScanner.ContractMemberDeclarations(Set.of(), Set.of("jp/noids/ui/l/n.c:Z")));
        final var report = AsmEmissionContractScanner.scan(
                tempDir, Set.of(), Map.of(), Set.of(CONTRACT_ID), declarations, BytecodeContractTable.DEFAULT_RESOLVER);

        assertEquals(1, report.resolvedHostFields(), report.toString());
        assertTrue(
                report.undeclaredEmittedFields().isEmpty(),
                report.undeclaredEmittedFields().toString());
        assertEquals(
                1,
                report.unresolvableEmittedMembers().size(),
                report.unresolvableEmittedMembers().toString());
        assertTrue(
                report.unresolvableEmittedMembers().iterator().next().contains("emitUnknownAliasField"),
                report.unresolvableEmittedMembers().toString());
    }

    @Test
    void tracksDefaultPackageAndJpLive2dEmittedMembersAndSkipsExternalDependencies() throws Exception {
        final String cls = BASE_PKG + "DefaultPackageEmitter";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, cls, null, "org/objectweb/asm/MethodVisitor", null);
        cw.visitSource("DefaultPackageEmitter.java", null);

        emitContractBindingInit(cw, cls, CONTRACT_ID);

        final MethodVisitor emit = cw.visitMethod(Opcodes.ACC_PUBLIC, "emit", "()V", null, null);
        emit.visitCode();
        // Default-package host class method + field
        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        emit.visitLdcInsn("T");
        emit.visitLdcInsn("a");
        emit.visitLdcInsn("()V");
        emit.visitInsn(Opcodes.ICONST_0);
        emit.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);

        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitIntInsn(Opcodes.SIPUSH, Opcodes.GETFIELD);
        emit.visitLdcInsn("R");
        emit.visitLdcInsn("f");
        emit.visitLdcInsn("I");
        emit.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);

        // jp/live2d/ host class method
        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKESTATIC);
        emit.visitLdcInsn("jp/live2d/util/Bridge");
        emit.visitLdcInsn("sync");
        emit.visitLdcInsn("()V");
        emit.visitInsn(Opcodes.ICONST_0);
        emit.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);

        // External non-host calls (JOGL, FlatLaf, JDK) must be skipped
        for (final String extOwner :
                List.of("com/jogamp/opengl/GL2", "com/formdev/flatlaf/FlatLaf", "java/lang/String")) {
            emit.visitVarInsn(Opcodes.ALOAD, 0);
            emit.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
            emit.visitLdcInsn(extOwner);
            emit.visitLdcInsn("noop");
            emit.visitLdcInsn("()V");
            emit.visitInsn(Opcodes.ICONST_0);
            emit.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "org/objectweb/asm/MethodVisitor",
                    "visitMethodInsn",
                    "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                    false);
        }

        emit.visitInsn(Opcodes.RETURN);
        emit.visitMaxs(0, 0);
        emit.visitEnd();
        cw.visitEnd();
        writeClass(cls, cw.toByteArray());

        // Undeclared default-package and jp/live2d/ targets must be flagged fail-closed
        final var undeclaredReport = AsmEmissionContractScanner.scan(
                tempDir,
                Set.of(),
                Map.of(),
                Set.of(CONTRACT_ID),
                Map.of(CONTRACT_ID, AsmEmissionContractScanner.ContractMemberDeclarations.EMPTY),
                BytecodeContractTable.DEFAULT_RESOLVER);
        assertEquals(2, undeclaredReport.resolvedHostCallees(), undeclaredReport.toString());
        assertEquals(1, undeclaredReport.resolvedHostFields(), undeclaredReport.toString());
        assertEquals(2, undeclaredReport.undeclaredEmittedCallees().size(), undeclaredReport.toString());
        assertEquals(1, undeclaredReport.undeclaredEmittedFields().size(), undeclaredReport.toString());
        assertTrue(
                undeclaredReport.undeclaredEmittedCallees().stream().anyMatch(s -> s.contains("T.a()V")),
                undeclaredReport.undeclaredEmittedCallees().toString());
        assertTrue(
                undeclaredReport.undeclaredEmittedCallees().stream()
                        .anyMatch(s -> s.contains("jp/live2d/util/Bridge.sync()V")),
                undeclaredReport.undeclaredEmittedCallees().toString());
        assertTrue(
                undeclaredReport.undeclaredEmittedFields().stream().anyMatch(s -> s.contains("R.f:I")),
                undeclaredReport.undeclaredEmittedFields().toString());

        // When declared in the contract, scan succeeds with zero undeclared members
        final var declaredReport = AsmEmissionContractScanner.scan(
                tempDir,
                Set.of(),
                Map.of(),
                Set.of(CONTRACT_ID),
                Map.of(
                        CONTRACT_ID,
                        new AsmEmissionContractScanner.ContractMemberDeclarations(
                                Set.of("T.a()V", "jp/live2d/util/Bridge.sync()V"), Set.of("R.f:I"))),
                BytecodeContractTable.DEFAULT_RESOLVER);
        assertTrue(declaredReport.undeclaredEmittedCallees().isEmpty(), declaredReport.toString());
        assertTrue(declaredReport.undeclaredEmittedFields().isEmpty(), declaredReport.toString());
    }

    private static void emitContractBindingInit(final ClassWriter cw, final String cls, final String contractId) {
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitIntInsn(Opcodes.SIPUSH, Opcodes.ASM9);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "org/objectweb/asm/MethodVisitor", "<init>", "(I)V", false);
        init.visitLdcInsn(contractId);
        init.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                AsmEmissionContractScanner.CONTRACT_TABLE_OWNER,
                AsmEmissionContractScanner.CONTRACT_LOAD_METHOD,
                AsmEmissionContractScanner.CONTRACT_LOAD_DESC,
                false);
        init.visitInsn(Opcodes.POP);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
    }

    private static void emitStringGetter(
            final ClassWriter cw, final String owner, final String methodName, final String fieldName) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, owner, fieldName, "Ljava/lang/String;");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private void writeClass(final String internalName, final byte[] bytes) throws Exception {
        final Path path = tempDir.resolve(internalName + ".class");
        Files.createDirectories(path.getParent());
        Files.write(path, bytes);
    }
}
