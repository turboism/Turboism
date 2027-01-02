package dev.turboism.gradle.internal;

import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ArchiveOperations;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemLocation;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Reusable configuration-cache-compatible task types and argument providers for Turboism's build
 * and verification scripts.
 */
public final class TaskSupport {

    private TaskSupport() {}

    /**
     * Maps resolved {@code pluginShared} archive locations into unpackable file trees using
     * {@link ArchiveOperations} without capturing a Gradle script object.
     *
     * @param elements provider of resolved configuration elements
     * @param archiveOperations Gradle archive operations service
     * @return provider of directories and zip trees suitable for {@code Jar.from(...)}
     */
    public static Provider<List<Object>> expandPluginSharedElements(
            Provider<java.util.Set<FileSystemLocation>> elements, ArchiveOperations archiveOperations) {
        return elements.map(locations -> {
            List<Object> expanded = new ArrayList<>(locations.size());
            for (FileSystemLocation location : locations) {
                File file = location.getAsFile();
                expanded.add(file.isDirectory() ? file : archiveOperations.zipTree(file));
            }
            return expanded;
        });
    }

    /**
     * {@link CommandLineArgumentProvider} that passes a directory's absolute path as a JVM system
     * property without capturing a script object.
     */
    public static final class DirectorySystemPropertyArgProvider implements CommandLineArgumentProvider {

        /** Serialized propertyName field. */
        private final String propertyName;
        /** Serialized directory field. */
        private final Provider<org.gradle.api.file.Directory> directory;

        /**
         * Creates a new directory system-property provider.
         *
         * @param propertyName JVM system property name (without {@code -D})
         * @param directory directory provider
         */
        public DirectorySystemPropertyArgProvider(
                String propertyName, Provider<org.gradle.api.file.Directory> directory) {
            this.propertyName = propertyName;
            this.directory = directory;
        }

        /** @return system property name */
        @Input
        public String getPropertyName() {
            return propertyName;
        }

        /** @return input directory */
        @InputDirectory
        @PathSensitive(PathSensitivity.RELATIVE)
        public Provider<org.gradle.api.file.Directory> getDirectory() {
            return directory;
        }

        @Override
        public Iterable<String> asArguments() {
            return List.of(
                    "-D" + propertyName + "=" + directory.get().getAsFile().getAbsolutePath());
        }
    }

    /**
     * {@link CommandLineArgumentProvider} that passes {@code -javaagent:<jar>=<options>} for a
     * built agent archive without capturing a script object.
     */
    public static final class JavaAgentArgProvider implements CommandLineArgumentProvider {

        /** Serialized agentJar field. */
        private final Provider<org.gradle.api.file.RegularFile> agentJar;
        /** Serialized agentOptions field. */
        private final String agentOptions;

        /**
         * Creates a new javaagent argument provider.
         *
         * @param agentJar agent JAR file provider
         * @param agentOptions options string appended after {@code =}
         */
        public JavaAgentArgProvider(Provider<org.gradle.api.file.RegularFile> agentJar, String agentOptions) {
            this.agentJar = agentJar;
            this.agentOptions = agentOptions;
        }

        /** @return agent JAR input file */
        @InputFile
        @PathSensitive(PathSensitivity.NONE)
        public Provider<org.gradle.api.file.RegularFile> getAgentJar() {
            return agentJar;
        }

        /** @return javaagent options string */
        @Input
        public String getAgentOptions() {
            return agentOptions;
        }

        @Override
        public Iterable<String> asArguments() {
            return List.of("-javaagent:" + agentJar.get().getAsFile().getAbsolutePath() + "=" + agentOptions);
        }
    }

    /**
     * Configuration-cache-compatible task that writes a UTF-8 text payload to an output file.
     */
    @CacheableTask
    public abstract static class WriteTextFileTask extends DefaultTask {

        /**
         * UTF-8 text content to write.
         *
         * @return uTF-8 text content to write
         */
        @Input
        public abstract Property<String> getContent();

        /**
         * Destination file to write.
         *
         * @return destination file to write
         */
        @OutputFile
        public abstract RegularFileProperty getOutputFile();

        /** Writes {@link #getContent()} to {@link #getOutputFile()}. */
        @TaskAction
        public void write() {
            File target = getOutputFile().get().getAsFile();
            try {
                File parent = target.getParentFile();
                if (parent != null) {
                    Files.createDirectories(parent.toPath());
                }
                Files.writeString(target.toPath(), getContent().get(), StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
    }

    /**
     * Configuration-cache-compatible verification task that checks the bootstrap fat JAR bundles
     * all required license and notice entries.
     */
    public abstract static class CheckBootstrapJarLicensesTask extends DefaultTask {

        /**
         * Built bootstrap fat JAR file.
         *
         * @return built bootstrap fat JAR file
         */
        @InputFile
        @PathSensitive(PathSensitivity.NONE)
        public abstract RegularFileProperty getJarFile();

        /**
         * Required JAR entry paths that must be present.
         *
         * @return required JAR entry paths that must be present
         */
        @Input
        public abstract ListProperty<String> getRequiredEntries();

        /** Verifies every required entry is present in {@link #getJarFile()}. */
        @TaskAction
        public void verify() {
            File jar = getJarFile().get().getAsFile();
            List<String> missing = new ArrayList<>();
            try (JarFile archive = new JarFile(jar)) {
                for (String entry : getRequiredEntries().get()) {
                    if (archive.getJarEntry(entry) == null) {
                        missing.add(entry);
                    }
                }
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            if (!missing.isEmpty()) {
                throw new GradleException("Bootstrap fat JAR is missing license/notice entries: " + missing);
            }
        }
    }

    /**
     * Serializable descriptor for verifying one official plugin's packaged localized READMEs.
     */
    public static final class PluginReadmeSpec implements Serializable {
        private static final long serialVersionUID = 1L;

        /** Serialized projectPath field. */
        private final String projectPath;
        /** Serialized projectDirPath field. */
        private final String projectDirPath;
        /** Serialized jarFilePath field. */
        private final String jarFilePath;

        /**
         * Creates a plugin README verification spec.
         *
         * @param projectPath Gradle project path
         * @param projectDirPath absolute path to the plugin project directory
         * @param jarFilePath absolute path to the built plugin JAR
         */
        public PluginReadmeSpec(String projectPath, String projectDirPath, String jarFilePath) {
            this.projectPath = projectPath;
            this.projectDirPath = projectDirPath;
            this.jarFilePath = jarFilePath;
        }

        /** @return Gradle project path */
        public String projectPath() {
            return projectPath;
        }

        /** @return absolute path to plugin directory */
        public String projectDirPath() {
            return projectDirPath;
        }

        /** @return absolute path to built JAR */
        public String jarFilePath() {
            return jarFilePath;
        }
    }

    /**
     * Configuration-cache-compatible task that verifies every official plugin's localized README
     * files are packaged byte-for-byte in its JAR.
     */
    @CacheableTask
    public abstract static class VerifyFirstPartyPluginReadmesTask extends DefaultTask {

        /**
         * Tracked release plugin list, settings, and source README files.
         *
         * @return tracked release plugin list, settings, and source README files
         */
        @InputFiles
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract ConfigurableFileCollection getSourceInputs();

        /**
         * Built plugin JAR files.
         *
         * @return built plugin JAR files
         */
        @InputFiles
        @PathSensitive(PathSensitivity.NONE)
        public abstract ConfigurableFileCollection getPluginJars();

        /**
         * Serializable plugin path/dir/JAR specs.
         *
         * @return serializable plugin path/dir/JAR specs
         */
        @Input
        public abstract ListProperty<PluginReadmeSpec> getPluginSpecs();

        /**
         * Localized README filenames to verify in each JAR.
         *
         * @return localized README filenames to verify in each JAR
         */
        @Input
        public abstract ListProperty<String> getReadmeVariants();

        /**
         * Verification stamp written only on success.
         *
         * @return verification stamp written only on success
         */
        @OutputFile
        public abstract RegularFileProperty getStampFile();

        /** Verifies all packaged plugin READMEs and writes the success stamp. */
        @TaskAction
        public void verify() {
            List<String> failures = new ArrayList<>();
            List<String> variants = getReadmeVariants().get();
            for (PluginReadmeSpec spec : getPluginSpecs().get()) {
                File jar = new File(spec.jarFilePath());
                if (!jar.isFile()) {
                    failures.add(spec.projectPath() + ": built JAR is missing");
                    continue;
                }
                try (JarFile archive = new JarFile(jar)) {
                    for (String filename : variants) {
                        File source = new File(spec.projectDirPath(), filename);
                        if (!source.isFile()) {
                            failures.add(spec.projectPath() + ": " + filename + " is missing");
                            continue;
                        }
                        String readmePath = "META-INF/turboism/readme/" + filename;
                        List<JarEntry> matches = new ArrayList<>();
                        Enumeration<JarEntry> entries = archive.entries();
                        while (entries.hasMoreElements()) {
                            JarEntry entry = entries.nextElement();
                            if (readmePath.equals(entry.getName())) {
                                matches.add(entry);
                            }
                        }
                        if (matches.size() != 1) {
                            failures.add(spec.projectPath() + ": expected exactly one " + readmePath + " entry; found "
                                    + matches.size());
                            continue;
                        }
                        byte[] packaged;
                        try (var in = archive.getInputStream(matches.get(0))) {
                            packaged = in.readAllBytes();
                        }
                        byte[] expected = Files.readAllBytes(source.toPath());
                        if (!java.util.Arrays.equals(packaged, expected)) {
                            failures.add(spec.projectPath() + ": packaged " + filename + " differs from source");
                        }
                    }
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            }
            if (!failures.isEmpty()) {
                throw new GradleException(
                        "Official plugin README verification failed:\n" + String.join("\n", failures));
            }
            VerificationStamps.writeStamp(getStampFile().get().getAsFile());
        }
    }

    /**
     * Configuration-cache-compatible task that verifies the Turboism preview bundle layout and
     * performance-probe validation bundle isolation.
     */
    @CacheableTask
    public abstract static class CheckPreviewBundleLayoutTask extends DefaultTask {

        /**
         * Built preview bundle directory.
         *
         * @return built preview bundle directory
         */
        @InputDirectory
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract DirectoryProperty getPreviewBundleDir();

        /**
         * Built performance probe validation bundle directory.
         *
         * @return built performance probe validation bundle directory
         */
        @InputDirectory
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract DirectoryProperty getPerformanceProbeValidationDir();

        /**
         * Script file whose layout rules govern this check.
         *
         * @return script file whose layout rules govern this check
         */
        @InputFile
        @PathSensitive(PathSensitivity.RELATIVE)
        public abstract RegularFileProperty getRulesScriptFile();

        /**
         * Verification stamp written only on success.
         *
         * @return verification stamp written only on success
         */
        @OutputFile
        public abstract RegularFileProperty getStampFile();

        /** Runs preview bundle and probe validation bundle layout checks, then writes the stamp. */
        @TaskAction
        public void verify() {
            verifyPreviewBundle(getPreviewBundleDir().get().getAsFile());
            verifyPerformanceProbeValidationBundle(
                    getPerformanceProbeValidationDir().get().getAsFile());
            VerificationStamps.writeStamp(getStampFile().get().getAsFile());
        }

        private static void verifyPreviewBundle(File root) {
            List<String> required = List.of(
                    "turboism-agent.jar",
                    "launch-cubism-turboism.bat",
                    "launch-cubism-turboism.ps1",
                    "run-preview.bat",
                    "README.md",
                    "plugins/project-inspector.jar",
                    "plugins/recent-preview.jar",
                    "plugins/recent-project-board.jar",
                    "plugins/perf-stats.jar",
                    "plugins/ui-theme.jar",
                    "plugins/scene-palette-enhancer.jar",
                    "plugins/mesh-edit-mirror-axis-enhance.jar",
                    "plugins/selection-brush.jar");
            List<String> missing = required.stream()
                    .filter(rel -> !new File(root, rel).isFile())
                    .collect(Collectors.toList());
            if (!missing.isEmpty()) {
                throw new GradleException("Preview bundle is missing: " + missing);
            }
            File graalLibDir = new File(root, "graal/lib");
            File[] graalFiles = graalLibDir.listFiles();
            boolean hasSdk = false;
            if (graalFiles != null) {
                for (File f : graalFiles) {
                    if (f.getName().startsWith("sdk-") && f.getName().endsWith(".jar")) {
                        hasSdk = true;
                        break;
                    }
                }
            }
            if (!hasSdk) {
                throw new GradleException("Windows preview bundle is missing the Turboism SDK dependency");
            }
            verifyPreviewLaunchers(root);
            verifyPreviewAgentJar(new File(root, "turboism-agent.jar"));
        }

        private static void verifyPreviewLaunchers(File root) {
            try {
                String launcher = Files.readString(new File(root, "launch-cubism-turboism.ps1").toPath());
                String lower = launcher.toLowerCase(java.util.Locale.ROOT);
                if (lower.contains("cubism-hook-agent")
                        || lower.contains("env:java_tool_options")
                        || lower.contains("setenvironmentvariable")) {
                    throw new GradleException(
                            "Preview launcher must not reuse the legacy agent or write JVM option environment variables");
                }
                List<String> requiredTokens = List.of(
                        "[string]$CubismJava",
                        "TURBOISM_GRAAL_JAVA",
                        "TURBOISM_GRAALVM_HOME",
                        "GRAALVM_HOME",
                        "graalvm\\bin\\java.exe");
                List<String> missingTokens = requiredTokens.stream()
                        .filter(token -> !launcher.contains(token))
                        .collect(Collectors.toList());
                if (!missingTokens.isEmpty()) {
                    throw new GradleException(
                            "Preview launcher is missing dual-JVM Graal configuration: " + missingTokens);
                }
                String runBat = Files.readString(new File(root, "run-preview.bat").toPath());
                if (!runBat.contains("call \"%~dp0launch-cubism-turboism.bat\"")) {
                    throw new GradleException("run-preview.bat must preserve the quoted preview path");
                }
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }

        private static void verifyPreviewAgentJar(File agentJar) {
            try (JarFile jar = new JarFile(agentJar)) {
                Attributes attributes = jar.getManifest().getMainAttributes();
                if (!"dev.turboism.bootstrap.TurboismAgent".equals(attributes.getValue("Premain-Class"))
                        || !"dev.turboism.bootstrap.TurboismAgent".equals(attributes.getValue("Agent-Class"))) {
                    throw new GradleException("Preview agent manifest is missing the Turboism agent entrypoints");
                }
                String verification = "META-INF/turboism/verification/cubism-5.3.02-project-workspace.json";
                if (jar.getJarEntry(verification) == null) {
                    throw new GradleException("Preview agent is missing embedded verification record " + verification);
                }
                List<String> required = List.of(
                        "dev/turboism/adapter/cubism/performance/PerformanceProbeRecorder.class",
                        "dev/turboism/adapter/cubism/performance/PerformanceProbeMethodTransformer.class",
                        "dev/turboism/adapter/cubism/performance/PerformanceProbeTargets.class",
                        "dev/turboism/adapter/cubism/performance/NativePerformanceProbeBridge.class",
                        "dev/turboism/adapter/cubism/performance/PerformanceFpsHook.class",
                        "dev/turboism/adapter/cubism/performance/PerformanceFpsHookRegistry.class",
                        "dev/turboism/bootstrap/installer/probe/PerformanceFpsHookInstaller.class",
                        "dev/turboism/bootstrap/carrier/PerformanceProbeCarrier.class",
                        "dev/turboism/bootstrap/carrier/PerformanceProbeCallback.class",
                        "dev/turboism/bootstrap/installer/probe/VerifiedPerformanceProbeInstaller.class");
                List<String> missing = required.stream()
                        .filter(entry -> jar.getJarEntry(entry) == null)
                        .collect(Collectors.toList());
                if (!missing.isEmpty()) {
                    throw new GradleException("Preview agent is missing probe/FPS implementation classes: " + missing);
                }
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }

        private static void verifyPerformanceProbeValidationBundle(File root) {
            File agentJar = new File(root, "turboism-agent.jar");
            if (!agentJar.isFile()) {
                throw new GradleException("Performance probe validation bundle is missing turboism-agent.jar");
            }
            try (JarFile jar = new JarFile(agentJar)) {
                List<String> required = List.of(
                        "dev/turboism/adapter/cubism/performance/PerformanceProbeReportWriter.class",
                        "dev/turboism/adapter/cubism/performance/PerformanceProbeMethodTransformer.class",
                        "dev/turboism/adapter/cubism/performance/PerformanceProbeRecorder.class",
                        "dev/turboism/adapter/cubism/performance/PerformanceProbeTargets.class",
                        "dev/turboism/adapter/cubism/performance/PerformanceProbeRollbackWriter.class",
                        "dev/turboism/adapter/cubism/performance/NativePerformanceProbeBridge.class",
                        "dev/turboism/bootstrap/installer/probe/VerifiedPerformanceProbeInstaller.class",
                        "dev/turboism/bootstrap/carrier/PerformanceProbeCarrier.class");
                List<String> missing = required.stream()
                        .filter(entry -> jar.getJarEntry(entry) == null)
                        .collect(Collectors.toList());
                if (!missing.isEmpty()) {
                    throw new GradleException("Validation agent is missing probe implementation classes: " + missing);
                }
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            if (!new File(root, "lib/performance-probe-carrier.jar").isFile()) {
                throw new GradleException(
                        "Performance probe validation bundle is missing lib/performance-probe-carrier.jar");
            }
        }
    }
}
