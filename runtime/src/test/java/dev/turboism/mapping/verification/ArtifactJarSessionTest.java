package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StructureVerificationReport;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.mapping.verification.jar.HostClassSourceAttestor;
import dev.turboism.mapping.verification.jar.StaticSelectorVerifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArtifactJarSessionTest {

    @TempDir
    Path tempDir;

    @Test
    void reusesOpenArchiveAcrossNestedScopesAndClosesOnOutermostExit() throws Exception {
        final Path archive = writeJar("shared.jar", "entry.txt", "v1");
        final JarFile borrowed;
        try (ArtifactJarSession outer = ArtifactJarSession.open();
                ArtifactJarSession.JarHandle first = ArtifactJarSession.openJar(archive)) {
            borrowed = first.jar();
            try (ArtifactJarSession inner = ArtifactJarSession.open();
                    ArtifactJarSession.JarHandle second = ArtifactJarSession.openJar(archive)) {
                assertSame(borrowed, second.jar(), "nested session must reuse the same open JarFile");
            }
            assertTrue(borrowed.getJarEntry("entry.txt") != null, "inner close must keep outer archive open");
        }
        assertThrows(IllegalStateException.class, () -> borrowed.getJarEntry("entry.txt"));
    }

    @Test
    void reopensArchiveWhenFileChangesMidSession() throws Exception {
        final Path archive = writeJar("mutated.jar", "entry.txt", "v1");
        try (ArtifactJarSession session = ArtifactJarSession.open()) {
            final JarFile initial;
            try (ArtifactJarSession.JarHandle first = ArtifactJarSession.openJar(archive)) {
                initial = first.jar();
            }
            Files.write(archive, new byte[] {0}, StandardOpenOption.APPEND);
            try (ArtifactJarSession.JarHandle refreshed = ArtifactJarSession.openJar(archive)) {
                assertNotSame(initial, refreshed.jar(), "modified artifact must reopen a fresh JarFile");
            }
        }
    }

    @Test
    void closesStandaloneHandleOutsideSession() throws Exception {
        final Path archive = writeJar("standalone.jar", "entry.txt", "v1");
        final JarFile opened;
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(archive)) {
            opened = handle.jar();
            assertTrue(opened.getJarEntry("entry.txt") != null);
        }
        assertThrows(IllegalStateException.class, () -> opened.getJarEntry("entry.txt"));
    }

    @Test
    void joinedWorkerSharesParentArchiveAndAttestedOwnersWithoutClosingParent() throws Exception {
        final Path archive = writeJar("worker-shared.jar", "entry.txt", "v1");
        final ClassLoader loader = getClass().getClassLoader();
        final JarFile parentJar;
        try (ArtifactJarSession parent = ArtifactJarSession.open();
                ArtifactJarSession.JarHandle first = ArtifactJarSession.openJar(archive)) {
            parentJar = first.jar();
            final ArtifactJarSession.Scope scope = ArtifactJarSession.capture();
            final java.util.concurrent.atomic.AtomicReference<JarFile> workerJar =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final java.util.concurrent.atomic.AtomicReference<Throwable> workerError =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final Thread worker = new Thread(() -> {
                try (ArtifactJarSession ignored = ArtifactJarSession.join(scope);
                        ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(archive)) {
                    workerJar.set(handle.jar());
                    ArtifactJarSession.markOwnerAttested(archive, loader, "com/example/WorkerOwner");
                } catch (Throwable failure) {
                    workerError.set(failure);
                }
            });
            worker.start();
            worker.join(5_000L);
            assertTrue(workerError.get() == null, "worker failed: " + workerError.get());
            assertSame(parentJar, workerJar.get(), "joined worker must share parent JarFile");
            assertTrue(
                    ArtifactJarSession.isOwnerAttested(archive, loader, "com/example/WorkerOwner"),
                    "parent session must observe owners attested by joined worker");
            assertTrue(parentJar.getJarEntry("entry.txt") != null, "worker close must keep parent archive open");
        }
        assertThrows(IllegalStateException.class, () -> parentJar.getJarEntry("entry.txt"));
    }

    @Test
    void verificationLaneIsSharedAcrossNestedSessionsAndShutDownOnOutermostClose() throws Exception {
        final java.util.concurrent.ExecutorService lane;
        try (ArtifactJarSession outer = ArtifactJarSession.open()) {
            lane = ArtifactJarSession.verificationLane();
            assertTrue(lane != null, "active session must provide a verification lane");
            try (ArtifactJarSession inner = ArtifactJarSession.open()) {
                assertSame(lane, ArtifactJarSession.verificationLane(), "nested session must reuse the same lane");
            }
            assertTrue(!lane.isShutdown(), "inner close must not shut down the shared lane");
            final ArtifactJarSession.Scope scope = ArtifactJarSession.capture();
            final java.util.concurrent.Future<Boolean> workerCheck = lane.submit(() -> {
                try (ArtifactJarSession ignored = ArtifactJarSession.join(scope)) {
                    final Thread current = Thread.currentThread();
                    return current.isDaemon()
                            && current.getName().startsWith("turboism-verify-")
                            && ArtifactJarSession.isVerificationLaneWorker();
                }
            });
            assertTrue(workerCheck.get(5, java.util.concurrent.TimeUnit.SECONDS));
        }
        assertTrue(lane.isShutdown(), "outermost session close must shut down the shared verification lane");
    }

    @Test
    void hostClassSourceAttestorReusesSharedLaneAndAvoidsDeadlockWhenInvokedFromLaneWorker() throws Exception {
        final int ownerCount = 10;
        final Path jar = tempDir.resolve("multi-owner-attest.jar");
        final java.util.List<StaticSelector> selectors = new java.util.ArrayList<>(ownerCount);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            for (int i = 0; i < ownerCount; i++) {
                final String internalName = "synthetic/attest/Owner" + i;
                final org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(0);
                writer.visit(
                        org.objectweb.asm.Opcodes.V17,
                        org.objectweb.asm.Opcodes.ACC_PUBLIC,
                        internalName,
                        null,
                        "java/lang/Object",
                        null);
                writer.visitEnd();
                output.putNextEntry(new JarEntry(internalName + ".class"));
                output.write(writer.toByteArray());
                output.closeEntry();
                selectors.add(StaticSelector.classSelector("owner." + i, internalName));
            }
        }
        final HostClassSourceAttestor attestor = new HostClassSourceAttestor();
        try (java.net.URLClassLoader loader1 = new java.net.URLClassLoader(
                        new java.net.URL[] {jar.toUri().toURL()}, null);
                java.net.URLClassLoader loader2 = new java.net.URLClassLoader(
                        new java.net.URL[] {jar.toUri().toURL()}, null);
                ArtifactJarSession session = ArtifactJarSession.open()) {
            // 1. Calling thread with active session must reuse the shared lane (no turboism-attest pool).
            attestor.attest(jar, loader1, selectors);
            for (int i = 0; i < ownerCount; i++) {
                assertTrue(ArtifactJarSession.isOwnerAttested(jar, loader1, "synthetic/attest/Owner" + i));
            }
            for (final Thread thread : Thread.getAllStackTraces().keySet()) {
                assertTrue(
                        !thread.getName().startsWith("turboism-attest"),
                        "unexpected per-slice attestation thread created: " + thread.getName());
            }

            // 2. Nested attestation from EVERY lane worker concurrently must run inline and never deadlock.
            final java.util.concurrent.ExecutorService lane = ArtifactJarSession.verificationLane();
            final ArtifactJarSession.Scope scope = ArtifactJarSession.capture();
            final int concurrentWorkers = 4;
            final java.util.concurrent.CountDownLatch allInside =
                    new java.util.concurrent.CountDownLatch(concurrentWorkers);
            final java.util.List<java.util.concurrent.Future<Void>> futures = new java.util.ArrayList<>();
            for (int w = 0; w < concurrentWorkers; w++) {
                futures.add(lane.submit(() -> {
                    try (ArtifactJarSession ignored = ArtifactJarSession.join(scope)) {
                        assertTrue(ArtifactJarSession.isVerificationLaneWorker());
                        allInside.countDown();
                        attestor.attest(jar, loader2, selectors);
                        return null;
                    }
                }));
            }
            for (final java.util.concurrent.Future<Void> future : futures) {
                future.get(15, java.util.concurrent.TimeUnit.SECONDS);
            }
            for (int i = 0; i < ownerCount; i++) {
                assertTrue(ArtifactJarSession.isOwnerAttested(jar, loader2, "synthetic/attest/Owner" + i));
            }
        }
    }

    @Test
    void openJarRejectsCorruptArchiveBothInsideAndOutsideSession() throws Exception {
        final Path corrupt = tempDir.resolve("corrupt.jar");
        Files.writeString(corrupt, "not a jar archive", StandardCharsets.UTF_8);

        assertThrows(java.io.IOException.class, () -> ArtifactJarSession.openJar(corrupt));
        try (ArtifactJarSession session = ArtifactJarSession.open()) {
            assertThrows(java.io.IOException.class, () -> ArtifactJarSession.openJar(corrupt));
        }
    }

    @Test
    void openJarSkipsSignatureVerificationWhenManifestSignatureMetadataIsPresent() throws Exception {
        final Path archive = tempDir.resolve("unverified-sig.jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(archive))) {
            output.putNextEntry(new JarEntry("META-INF/MANIFEST.MF"));
            output.write(("Manifest-Version: 1.0\r\n\r\n"
                            + "Name: entry.txt\r\n"
                            + "SHA-256-Digest: AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
            output.putNextEntry(new JarEntry("META-INF/FAKE.SF"));
            output.write("Signature-Version: 1.0\r\n".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
            output.putNextEntry(new JarEntry("entry.txt"));
            output.write("payload".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }

        try (ArtifactJarSession session = ArtifactJarSession.open();
                ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(archive)) {
            final JarEntry entry = handle.jar().getJarEntry("entry.txt");
            assertTrue(entry != null);
            try (var input = handle.jar().getInputStream(entry)) {
                assertTrue("payload".equals(new String(input.readAllBytes(), StandardCharsets.UTF_8)));
            }
            assertTrue(entry.getCertificates() == null, "non-verifying open must not verify JAR certificates");
        }
    }

    @Test
    void readClassBytesCachesWithinSessionAcrossWorkersAndClearsOnClose() throws Exception {
        final Path archive = writeJar("bytecode-cache.jar", "com/example/Host.class", "CAFEBABE-v1");
        final JarFile borrowed;
        try (ArtifactJarSession session = ArtifactJarSession.open();
                ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(archive)) {
            borrowed = handle.jar();
            final byte[] first = handle.readClassBytes("com/example/Host.class");
            assertTrue(first != null);
            assertTrue("CAFEBABE-v1".equals(new String(first, StandardCharsets.UTF_8)));
            // Mutate returned copy to verify defensive copying.
            first[0] = 'X';

            final byte[] second = ArtifactJarSession.readClassBytes(borrowed, "com/example/Host.class");
            assertTrue(second != null);
            assertTrue("CAFEBABE-v1".equals(new String(second, StandardCharsets.UTF_8)));

            final byte[] third = ArtifactJarSession.readClassBytes(archive, "com/example/Host.class");
            assertTrue(third != null);
            assertTrue("CAFEBABE-v1".equals(new String(third, StandardCharsets.UTF_8)));

            assertTrue(
                    ArtifactJarSession.readClassBytes(borrowed, "com/example/Absent.class") == null,
                    "missing entry must return null");

            final ArtifactJarSession.Scope scope = ArtifactJarSession.capture();
            final java.util.concurrent.atomic.AtomicReference<byte[]> workerBytes =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final java.util.concurrent.atomic.AtomicReference<Throwable> workerError =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final Thread worker = new Thread(() -> {
                try (ArtifactJarSession ignored = ArtifactJarSession.join(scope)) {
                    workerBytes.set(ArtifactJarSession.readClassBytes(borrowed, "com/example/Host.class"));
                } catch (Throwable failure) {
                    workerError.set(failure);
                }
            });
            worker.start();
            worker.join(5_000L);
            assertTrue(workerError.get() == null, "worker failed: " + workerError.get());
            assertTrue("CAFEBABE-v1".equals(new String(workerBytes.get(), StandardCharsets.UTF_8)));

            org.junit.jupiter.api.Assertions.assertEquals(
                    1,
                    ArtifactJarSession.classByteStreamReads(archive),
                    "multiple reads of the same class entry in one session must decompress from JAR only once");
        }
        assertThrows(IllegalStateException.class, () -> borrowed.getJarEntry("com/example/Host.class"));
    }

    @Test
    void readClassBytesReloadsWhenArchiveChangesMidSession() throws Exception {
        final Path archive = writeJar("bytecode-mutated.jar", "com/example/Host.class", "v1");
        try (ArtifactJarSession session = ArtifactJarSession.open()) {
            final byte[] before = ArtifactJarSession.readClassBytes(archive, "com/example/Host.class");
            assertTrue("v1".equals(new String(before, StandardCharsets.UTF_8)));
            org.junit.jupiter.api.Assertions.assertEquals(1, ArtifactJarSession.classByteStreamReads(archive));

            writeJar("bytecode-mutated.jar", "com/example/Host.class", "v2-updated");
            final byte[] after = ArtifactJarSession.readClassBytes(archive, "com/example/Host.class");
            assertTrue("v2-updated".equals(new String(after, StandardCharsets.UTF_8)));
            org.junit.jupiter.api.Assertions.assertEquals(1, ArtifactJarSession.classByteStreamReads(archive));
        }
    }

    @Test
    void readClassBytesDetectsSymlinkRetargetingMidSession() throws Exception {
        final Path v1 = writeJar("symlink-v1.jar", "com/example/Host.class", "payload-v1");
        final Path v2 = writeJar("symlink-v2.jar", "com/example/Host.class", "payload-v2");
        final Path link = tempDir.resolve("current-host.jar");
        try {
            Files.createSymbolicLink(link, v1);
        } catch (UnsupportedOperationException | java.io.IOException symlinksUnsupported) {
            return;
        }

        try (ArtifactJarSession session = ArtifactJarSession.open()) {
            final byte[] before = ArtifactJarSession.readClassBytes(link, "com/example/Host.class");
            assertTrue("payload-v1".equals(new String(before, StandardCharsets.UTF_8)));

            Files.delete(link);
            Files.createSymbolicLink(link, v2);

            final byte[] after = ArtifactJarSession.readClassBytes(link, "com/example/Host.class");
            assertTrue("payload-v2".equals(new String(after, StandardCharsets.UTF_8)));
        }
    }

    @Test
    void jarHandleReadClassBytesFailsAfterCloseAndAfterMidSessionEviction() throws Exception {
        final Path archive = writeJar("handle-lifecycle.jar", "com/example/Host.class", "v1");
        try (ArtifactJarSession session = ArtifactJarSession.open()) {
            final ArtifactJarSession.JarHandle closedHandle = ArtifactJarSession.openJar(archive);
            assertTrue("v1"
                    .equals(new String(closedHandle.readClassBytes("com/example/Host.class"), StandardCharsets.UTF_8)));
            closedHandle.close();
            assertThrows(java.io.IOException.class, () -> closedHandle.readClassBytes("com/example/Host.class"));

            final ArtifactJarSession.JarHandle staleHandle = ArtifactJarSession.openJar(archive);
            assertTrue("v1"
                    .equals(new String(staleHandle.readClassBytes("com/example/Host.class"), StandardCharsets.UTF_8)));
            // Mutate archive mid-session and trigger eviction of the prior CachedArchive.
            writeJar("handle-lifecycle.jar", "com/example/Host.class", "v2-evicted");
            final byte[] refreshed = ArtifactJarSession.readClassBytes(archive, "com/example/Host.class");
            assertTrue("v2-evicted".equals(new String(refreshed, StandardCharsets.UTF_8)));

            assertThrows(java.io.IOException.class, () -> staleHandle.readClassBytes("com/example/Host.class"));
            staleHandle.close();
        }
    }

    @Test
    void staticSelectorVerifierAndCustomClassLoaderAttestationDecompressEachClassEntryAtMostOnce() throws Exception {
        final int ownerCount = 4;
        final Path jar = tempDir.resolve("shared-verify-attest.jar");
        final java.util.List<StaticSelector> selectors = new java.util.ArrayList<>(ownerCount);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            for (int i = 0; i < ownerCount; i++) {
                final String internalName = "synthetic/shared/Owner" + i;
                final org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(0);
                writer.visit(
                        org.objectweb.asm.Opcodes.V17,
                        org.objectweb.asm.Opcodes.ACC_PUBLIC,
                        internalName,
                        null,
                        "java/lang/Object",
                        null);
                writer.visitEnd();
                output.putNextEntry(new JarEntry(internalName + ".class"));
                output.write(writer.toByteArray());
                output.closeEntry();
                selectors.add(StaticSelector.classSelector("shared.owner." + i, internalName));
            }
        }
        // Custom URLClassLoader subclass deliberately bypasses the exact URLClassLoader.class
        // fast path and exercises the bytecode-comparison fallback against ArtifactJarSession.
        try (java.net.URLClassLoader customLoader = new java.net.URLClassLoader(
                        new java.net.URL[] {jar.toUri().toURL()}, null) {};
                ArtifactJarSession session = ArtifactJarSession.open()) {
            final StaticSelectorVerifier verifier = new StaticSelectorVerifier();
            final StructureVerificationReport report = verifier.verifyStructure(jar, selectors);
            assertTrue(report.allVerified(), "all synthetic selectors must verify statically");
            org.junit.jupiter.api.Assertions.assertEquals(
                    ownerCount,
                    ArtifactJarSession.classByteStreamReads(jar),
                    "StaticSelectorVerifier must decompress each distinct class entry once");

            final HostClassSourceAttestor attestor = new HostClassSourceAttestor();
            attestor.attest(jar, customLoader, selectors);
            org.junit.jupiter.api.Assertions.assertEquals(
                    ownerCount,
                    ArtifactJarSession.classByteStreamReads(jar),
                    "HostClassSourceAttestor fallback must reuse cached class bytes without re-decompressing JAR");

            // A subsequent attestation pass in the same session (such as protected-export init)
            // hits attestedOwners and performs zero additional JAR stream reads.
            attestor.attest(jar, customLoader, selectors);
            for (int i = 0; i < ownerCount; i++) {
                assertTrue(ArtifactJarSession.isOwnerAttested(jar, customLoader, "synthetic/shared/Owner" + i));
            }
            org.junit.jupiter.api.Assertions.assertEquals(ownerCount, ArtifactJarSession.classByteStreamReads(jar));
        }
    }

    @Test
    void verifyCachedDigestReusesBoundSnapshotAndDetectsMutationOrSymlinkRetargetMidSession() throws Exception {
        final Path v1 = writeJar("verify-v1.jar", "entry.txt", "payload-v1");
        final Path v2 = writeJar("verify-v2.jar", "entry.txt", "payload-v2-longer");
        final HostArtifactDigest expectedV1 = HostArtifactDigest.from(v1);
        final HostArtifactDigest expectedV2 = HostArtifactDigest.from(v2);
        final HostArtifactDigestCache cache = new HostArtifactDigestCache();

        try (ArtifactJarSession session = ArtifactJarSession.open()) {
            org.junit.jupiter.api.Assertions.assertEquals(expectedV1, ArtifactJarSession.verifyCachedDigest(v1, cache));
            final long samplesAfterFirst = cache.contentSampleCount();
            for (int i = 0; i < 5; i++) {
                org.junit.jupiter.api.Assertions.assertEquals(
                        expectedV1, ArtifactJarSession.verifyCachedDigest(v1, cache));
            }
            org.junit.jupiter.api.Assertions.assertEquals(
                    samplesAfterFirst,
                    cache.contentSampleCount(),
                    "consecutive verifyCachedDigest calls in active session must reuse bound snapshot");

            // Append a byte so ArchiveStamp changes mid-session; verifyCachedDigest must re-measure immediately.
            Files.write(v1, new byte[] {0x7F}, StandardOpenOption.APPEND);
            final HostArtifactDigest mutatedV1 = HostArtifactDigest.from(v1);
            org.junit.jupiter.api.Assertions.assertEquals(mutatedV1, ArtifactJarSession.verifyCachedDigest(v1, cache));
            assertTrue(
                    cache.contentSampleCount() > samplesAfterFirst,
                    "ArchiveStamp change must invalidate session snapshot and trigger re-measurement");

            // Symlink retargeting mid-session must be detected immediately.
            final Path link = tempDir.resolve("verify-current.jar");
            try {
                Files.createSymbolicLink(link, v1);
            } catch (UnsupportedOperationException | java.io.IOException symlinksUnsupported) {
                return;
            }
            org.junit.jupiter.api.Assertions.assertEquals(
                    mutatedV1, ArtifactJarSession.verifyCachedDigest(link, cache));
            Files.delete(link);
            Files.createSymbolicLink(link, v2);
            org.junit.jupiter.api.Assertions.assertEquals(
                    expectedV2,
                    ArtifactJarSession.verifyCachedDigest(link, cache),
                    "symlink retargeting mid-session must immediately verify new target");
        }
    }

    @Test
    void hasClassEntryReadOnlyBytesAndMetadataCacheShareSingleReadAndParseConcurrently() throws Exception {
        final String owner = "synthetic/concurrent/SharedTarget";
        final Path jar = tempDir.resolve("concurrent-shared.jar");
        final org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(0);
        writer.visit(
                org.objectweb.asm.Opcodes.V17,
                org.objectweb.asm.Opcodes.ACC_PUBLIC | org.objectweb.asm.Opcodes.ACC_FINAL,
                owner,
                null,
                "java/lang/Object",
                null);
        writer.visitField(org.objectweb.asm.Opcodes.ACC_PRIVATE, "count", "I", null, null)
                .visitEnd();
        final var mv = writer.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "tick", "(I)V", null, null);
        mv.visitCode();
        mv.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        mv.visitMaxs(0, 2);
        mv.visitEnd();
        writer.visitEnd();
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            output.putNextEntry(new JarEntry(owner + ".class"));
            output.write(writer.toByteArray());
            output.closeEntry();
        }

        try (ArtifactJarSession session = ArtifactJarSession.open();
                ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(jar)) {
            final JarFile jarFile = handle.jar();
            assertTrue(ArtifactJarSession.hasClassEntry(jarFile, owner + ".class"));
            org.junit.jupiter.api.Assertions.assertFalse(
                    ArtifactJarSession.hasClassEntry(jarFile, "synthetic/concurrent/Missing.class"));
            org.junit.jupiter.api.Assertions.assertEquals(
                    0,
                    ArtifactJarSession.classByteStreamReads(jar),
                    "hasClassEntry must not decompress or read JAR streams");

            final long parsesBefore = StaticSelectorVerifier.parseCountForTests();
            final ArtifactJarSession.Scope scope = ArtifactJarSession.capture();
            final int workerCount = 6;
            final java.util.concurrent.CountDownLatch startGate = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.ExecutorService pool =
                    java.util.concurrent.Executors.newFixedThreadPool(workerCount);
            final java.util.List<java.util.concurrent.Future<Void>> futures = new java.util.ArrayList<>(workerCount);
            try {
                for (int i = 0; i < workerCount; i++) {
                    futures.add(pool.submit(() -> {
                        startGate.await();
                        try (ArtifactJarSession ignored = ArtifactJarSession.join(scope)) {
                            final var inspector =
                                    dev.turboism.adapter.cubism.optimization.HostMemberVerifier.bytecodeInspector(
                                            jarFile, null);
                            inspector.requireMethod(owner, "tick", "(I)V");
                            inspector.requireField(owner, "count", "I");
                            inspector.requireFinal(owner, "not final: ");
                            assertSame(
                                    ArtifactJarSession.metadataCache(jarFile),
                                    ArtifactJarSession.metadataCache(jar),
                                    "metadataCache(JarFile) must share the active session archive cache");
                            return null;
                        }
                    }));
                }
                startGate.countDown();
                for (final java.util.concurrent.Future<Void> future : futures) {
                    future.get(10, java.util.concurrent.TimeUnit.SECONDS);
                }
            } finally {
                pool.shutdownNow();
            }

            final byte[] ro1 = ArtifactJarSession.readClassBytesReadOnly(jarFile, owner + ".class");
            final byte[] ro2 = ArtifactJarSession.readClassBytesReadOnly(jarFile, owner + ".class");
            assertSame(ro1, ro2, "readClassBytesReadOnly must return cached byte[] without cloning");

            org.junit.jupiter.api.Assertions.assertEquals(
                    1,
                    ArtifactJarSession.classByteStreamReads(jar),
                    "concurrent inspectors must decompress each class entry at most once");
            org.junit.jupiter.api.Assertions.assertEquals(
                    1L,
                    StaticSelectorVerifier.parseCountForTests() - parsesBefore,
                    "concurrent inspectors must parse each class metadata at most once");
        }
    }

    @Test
    void handoffTransfersOpenArchiveAcrossThreadsAndClosesOnClaimExit() throws Exception {
        final Path archive = writeJar("handoff.jar", "entry.txt", "v1");
        final JarFile premainJar;
        final ArtifactJarSession.Handoff handoff;
        try (ArtifactJarSession premain = ArtifactJarSession.open()) {
            try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(archive)) {
                premainJar = handle.jar();
            }
            handoff = premain.detachForHandoff();
        }
        // Premain session closed after detach: archive stays open and premain thread is clean.
        assertTrue(!handoff.isClosed(), "detached handoff must remain open until claimed and closed");
        assertTrue(premainJar.getJarEntry("entry.txt") != null, "archive must remain open across handoff");
        assertTrue(ArtifactJarSession.capture() == null, "premain thread must not retain detached session binding");

        final java.util.concurrent.atomic.AtomicReference<JarFile> bootstrapJar =
                new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.concurrent.atomic.AtomicReference<Throwable> bootstrapError =
                new java.util.concurrent.atomic.AtomicReference<>();
        final Thread bootstrapThread = new Thread(() -> {
            try (ArtifactJarSession claimed = handoff.claim();
                    ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(archive)) {
                bootstrapJar.set(handle.jar());
            } catch (Throwable failure) {
                bootstrapError.set(failure);
            }
        });
        bootstrapThread.start();
        bootstrapThread.join(5_000L);
        assertTrue(bootstrapError.get() == null, "bootstrap thread failed: " + bootstrapError.get());
        assertSame(premainJar, bootstrapJar.get(), "claimed handoff must reuse the exact open JarFile from premain");
        assertTrue(handoff.isClosed(), "closing claimed session must mark handoff closed");
        assertThrows(IllegalStateException.class, () -> premainJar.getJarEntry("entry.txt"));
        assertThrows(IllegalStateException.class, handoff::claim);
    }

    @Test
    void unclaimedHandoffCloseReleasesArchiveImmediately() throws Exception {
        final Path archive = writeJar("unclaimed-handoff.jar", "entry.txt", "v1");
        final JarFile opened;
        final ArtifactJarSession.Handoff handoff;
        try (ArtifactJarSession session = ArtifactJarSession.open()) {
            try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(archive)) {
                opened = handle.jar();
            }
            handoff = session.detachForHandoff();
        }
        assertTrue(opened.getJarEntry("entry.txt") != null);
        handoff.close();
        assertTrue(handoff.isClosed());
        assertThrows(IllegalStateException.class, () -> opened.getJarEntry("entry.txt"));
        assertThrows(IllegalStateException.class, handoff::claim);
        // Closing an already closed handoff is idempotent.
        handoff.close();
    }

    private Path writeJar(final String fileName, final String entryName, final String content) throws Exception {
        final Path path = tempDir.resolve(fileName);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(path))) {
            output.putNextEntry(new JarEntry(entryName));
            output.write(content.getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return path;
    }
}
