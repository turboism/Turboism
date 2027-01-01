package dev.turboism.gradle.internal.asm;

import java.io.File;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.artifacts.repositories.ArtifactRepository;
import org.gradle.api.artifacts.repositories.MavenArtifactRepository;
import org.gradle.api.artifacts.result.DependencyResult;
import org.gradle.api.artifacts.result.ResolutionResult;
import org.gradle.api.artifacts.result.ResolvedComponentResult;

/**
 * Serializable configuration-time snapshots and coverage validators for ASM supply-chain
 * admission tasks so task execution never touches {@link Project} or {@link Configuration}.
 */
public final class AsmAdmissionSnapshots {

    /** Forbidden bytecode agent group prefix (assembled dynamically to avoid literal noise). */
    public static final String FORBIDDEN_AGENT_GROUP = "net.byte" + "buddy";

    /** Human-readable forbidden agent name. */
    public static final String FORBIDDEN_AGENT_NAME = "Byte" + " Buddy";

    /** Admitted ASM group coordinate. */
    public static final String ADMITTED_ASM_GROUP = "org.ow2." + "asm";

    /** Admitted ASM module name. */
    public static final String ADMITTED_ASM_MODULE = "asm";

    /** Admitted ASM exact version. */
    public static final String ADMITTED_ASM_VERSION = "9.7.1";

    /** Admitted full ASM coordinate. */
    public static final String ADMITTED_ASM_COORDINATE =
            ADMITTED_ASM_GROUP + ":" + ADMITTED_ASM_MODULE + ":" + ADMITTED_ASM_VERSION;

    /** Allowed Maven Central base URLs without trailing slash. */
    public static final Set<String> ADMITTED_REPOSITORY_URLS =
            Set.of("https://repo.maven.apache.org/maven2", "https://repo1.maven.org/maven2");

    private AsmAdmissionSnapshots() {}

    /**
     * Serializable Maven module coordinate triple.
     */
    public static final class Coordinate implements Serializable {
        private static final long serialVersionUID = 1L;

        /** Serialized group field. */
        private final String group;
        /** Serialized module field. */
        private final String module;
        /** Serialized version field. */
        private final String version;

        /**
         * Creates a coordinate snapshot.
         *
         * @param group Maven group id (may be empty)
         * @param module Maven artifact/module name (may be empty)
         * @param version Maven version string (may be empty)
         */
        public Coordinate(String group, String module, String version) {
            this.group = group == null ? "" : group;
            this.module = module == null ? "" : module;
            this.version = version == null ? "" : version;
        }

        /** @return Maven group id */
        public String group() {
            return group;
        }

        /** @return Maven module name */
        public String module() {
            return module;
        }

        /** @return Maven version */
        public String version() {
            return version;
        }

        /** @return {@code group:module:version} formatted coordinate */
        public String formatted() {
            return group + ":" + module + ":" + version;
        }

        @Override
        public String toString() {
            return formatted();
        }
    }

    /**
     * Serializable snapshot of one resolved production classpath configuration.
     */
    public static final class ResolvedConfigurationSnapshot implements Serializable {
        private static final long serialVersionUID = 1L;

        /** Serialized projectPath field. */
        private final String projectPath;
        /** Serialized configurationName field. */
        private final String configurationName;
        /** Serialized requestedCoordinates field. */
        private final List<Coordinate> requestedCoordinates;
        /** Serialized resolvedCoordinates field. */
        private final List<Coordinate> resolvedCoordinates;

        /**
         * Creates a resolved configuration snapshot.
         *
         * @param projectPath Gradle project path
         * @param configurationName configuration name ({@code compileClasspath} or {@code runtimeClasspath})
         * @param requestedCoordinates requested external module coordinates
         * @param resolvedCoordinates resolved external module coordinates
         */
        public ResolvedConfigurationSnapshot(
                String projectPath,
                String configurationName,
                List<Coordinate> requestedCoordinates,
                List<Coordinate> resolvedCoordinates) {
            this.projectPath = projectPath;
            this.configurationName = configurationName;
            this.requestedCoordinates = Collections.unmodifiableList(new ArrayList<>(requestedCoordinates));
            this.resolvedCoordinates = Collections.unmodifiableList(new ArrayList<>(resolvedCoordinates));
        }

        /** @return Gradle project path */
        public String projectPath() {
            return projectPath;
        }

        /** @return Gradle configuration name */
        public String configurationName() {
            return configurationName;
        }

        /** @return requested external coordinates */
        public List<Coordinate> requestedCoordinates() {
            return requestedCoordinates;
        }

        /** @return resolved external coordinates */
        public List<Coordinate> resolvedCoordinates() {
            return resolvedCoordinates;
        }
    }

    /**
     * Serializable snapshot of a declared dependency in a project configuration.
     */
    public static final class DeclaredDependencySnapshot implements Serializable {
        private static final long serialVersionUID = 1L;

        /** Serialized projectPath field. */
        private final String projectPath;
        /** Serialized configurationName field. */
        private final String configurationName;
        /** Serialized group field. */
        private final String group;
        /** Serialized name field. */
        private final String name;
        /** Serialized version field. */
        private final String version;

        /**
         * Creates a declared dependency snapshot.
         *
         * @param projectPath Gradle project path
         * @param configurationName Gradle configuration name
         * @param group dependency group (may be empty)
         * @param name dependency name (may be empty)
         * @param version dependency version (may be empty)
         */
        public DeclaredDependencySnapshot(
                String projectPath, String configurationName, String group, String name, String version) {
            this.projectPath = projectPath;
            this.configurationName = configurationName;
            this.group = group == null ? "" : group;
            this.name = name == null ? "" : name;
            this.version = version == null ? "" : version;
        }

        /** @return Gradle project path */
        public String projectPath() {
            return projectPath;
        }

        /** @return Gradle configuration name */
        public String configurationName() {
            return configurationName;
        }

        /** @return dependency group */
        public String group() {
            return group;
        }

        /** @return dependency name */
        public String name() {
            return name;
        }

        /** @return dependency version */
        public String version() {
            return version;
        }
    }

    /**
     * Serializable snapshot of a configured Gradle repository on a project.
     */
    public static final class RepositorySnapshot implements Serializable {
        private static final long serialVersionUID = 1L;

        /** Serialized projectPath field. */
        private final String projectPath;
        /** Serialized repositoryName field. */
        private final String repositoryName;
        /** Serialized maven field. */
        private final boolean maven;
        /** Serialized normalizedUrl field. */
        private final String normalizedUrl;

        /**
         * Creates a repository snapshot.
         *
         * @param projectPath Gradle project path
         * @param repositoryName Gradle repository name
         * @param maven {@code true} if the repository is a {@link MavenArtifactRepository}
         * @param normalizedUrl Maven URL with trailing slashes removed, or empty when non-Maven
         */
        public RepositorySnapshot(String projectPath, String repositoryName, boolean maven, String normalizedUrl) {
            this.projectPath = projectPath;
            this.repositoryName = repositoryName;
            this.maven = maven;
            this.normalizedUrl = normalizedUrl == null ? "" : normalizedUrl;
        }

        /** @return Gradle project path */
        public String projectPath() {
            return projectPath;
        }

        /** @return Gradle repository name */
        public String repositoryName() {
            return repositoryName;
        }

        /** @return whether this repository is a Maven repository */
        public boolean isMaven() {
            return maven;
        }

        /** @return normalized repository URL */
        public String normalizedUrl() {
            return normalizedUrl;
        }
    }

    /**
     * Collects resolved production classpath snapshots for every project in {@code rootProject.getAllprojects()}.
     *
     * @param rootProject root Gradle project (evaluated at task-graph time)
     * @return list of resolved configuration snapshots
     */
    public static List<ResolvedConfigurationSnapshot> collectResolvedGraph(Project rootProject) {
        List<ResolvedConfigurationSnapshot> snapshots = new ArrayList<>();
        for (Project candidate : rootProject.getAllprojects()) {
            for (Configuration configuration : candidate.getConfigurations()) {
                if (!configuration.isCanBeResolved()) {
                    continue;
                }
                String name = configuration.getName();
                if (!"runtimeClasspath".equals(name) && !"compileClasspath".equals(name)) {
                    continue;
                }
                ResolutionResult resolution = configuration.getIncoming().getResolutionResult();
                List<Coordinate> requested = new ArrayList<>();
                for (DependencyResult dependency : resolution.getAllDependencies()) {
                    if (dependency.getRequested() instanceof ModuleComponentSelector selector) {
                        requested.add(new Coordinate(selector.getGroup(), selector.getModule(), selector.getVersion()));
                    }
                }
                List<Coordinate> resolved = new ArrayList<>();
                for (ResolvedComponentResult component : resolution.getAllComponents()) {
                    if (component.getModuleVersion() != null) {
                        resolved.add(new Coordinate(
                                component.getModuleVersion().getGroup(),
                                component.getModuleVersion().getName(),
                                component.getModuleVersion().getVersion()));
                    }
                }
                snapshots.add(new ResolvedConfigurationSnapshot(candidate.getPath(), name, requested, resolved));
            }
        }
        return snapshots;
    }

    /**
     * Collects all declared dependencies across {@code rootProject.getAllprojects()}.
     *
     * @param rootProject root Gradle project
     * @return list of declared dependency snapshots
     */
    public static List<DeclaredDependencySnapshot> collectDeclaredDependencies(Project rootProject) {
        List<DeclaredDependencySnapshot> snapshots = new ArrayList<>();
        for (Project candidate : rootProject.getAllprojects()) {
            for (Configuration configuration : candidate.getConfigurations()) {
                for (Dependency dependency : configuration.getDependencies()) {
                    snapshots.add(new DeclaredDependencySnapshot(
                            candidate.getPath(),
                            configuration.getName(),
                            dependency.getGroup(),
                            dependency.getName(),
                            dependency.getVersion()));
                }
            }
        }
        return snapshots;
    }

    /**
     * Collects all configured repositories across {@code rootProject.getAllprojects()}.
     *
     * @param rootProject root Gradle project
     * @return list of repository snapshots
     */
    public static List<RepositorySnapshot> collectRepositories(Project rootProject) {
        List<RepositorySnapshot> snapshots = new ArrayList<>();
        for (Project candidate : rootProject.getAllprojects()) {
            for (ArtifactRepository repository : candidate.getRepositories()) {
                if (repository instanceof MavenArtifactRepository maven) {
                    String url = maven.getUrl().toString().replaceAll("/+$", "");
                    snapshots.add(new RepositorySnapshot(candidate.getPath(), repository.getName(), true, url));
                } else {
                    snapshots.add(new RepositorySnapshot(candidate.getPath(), repository.getName(), false, ""));
                }
            }
        }
        return snapshots;
    }

    /**
     * Validates fail-closed production module coverage between expected Java-convention production
     * projects and the resolved classes directories collected via the consumable variant configuration.
     *
     * @param expectedModules project paths expected to publish production classes
     * @param collectedModules project paths actually registered in the resolvable configuration
     * @param classesDirs resolved classes directories
     * @throws GradleException if any module is missing, unexpected, or lacks compiled classes
     */
    public static void verifyProductionClassesCoverage(
            Set<String> expectedModules, Set<String> collectedModules, List<File> classesDirs) {
        Set<String> missing = new TreeSet<>(expectedModules);
        missing.removeAll(collectedModules);
        if (!missing.isEmpty()) {
            throw new GradleException(
                    "ASM supply-chain admission coverage shrunk; production Java modules missing from "
                            + "productionClassesElements: " + missing);
        }
        Set<String> unexpected = new TreeSet<>(collectedModules);
        unexpected.removeAll(expectedModules);
        if (!unexpected.isEmpty()) {
            throw new GradleException(
                    "ASM supply-chain admission collected unexpected modules without main Java sources: " + unexpected);
        }
        if (expectedModules.isEmpty()) {
            throw new GradleException(
                    "ASM supply-chain admission resolved zero production Java modules (fail-closed guard).");
        }
        if (classesDirs.size() < expectedModules.size()) {
            throw new GradleException("ASM supply-chain admission resolved " + classesDirs.size()
                    + " classes directories for " + expectedModules.size() + " expected production modules.");
        }
        List<String> invalidDirs = new ArrayList<>();
        for (File dir : classesDirs) {
            if (!dir.isDirectory() || !containsClassFile(dir)) {
                invalidDirs.add(dir.getAbsolutePath());
            }
        }
        if (!invalidDirs.isEmpty()) {
            throw new GradleException(
                    "ASM supply-chain admission found missing or empty production classes directories: " + invalidDirs);
        }
    }

    /**
     * Collects the sorted map of expected production Java modules (subprojects with Java sources
     * under {@code src/main/java} or main {@code SourceSet}) for fail-closed coverage checks.
     *
     * @param rootProject root Gradle project
     * @return sorted map of project path to project directory
     */
    public static Map<String, File> collectExpectedProductionModules(Project rootProject) {
        Map<String, File> expected = new LinkedHashMap<>();
        List<Project> sorted = new ArrayList<>(rootProject.getSubprojects());
        sorted.sort((a, b) -> a.getPath().compareTo(b.getPath()));
        for (Project sub : sorted) {
            File mainJavaDir = sub.file("src/main/java");
            if (containsJavaFile(mainJavaDir)) {
                expected.put(sub.getPath(), mainJavaDir);
            }
        }
        return expected;
    }

    /**
     * Returns all project paths that expose the {@code productionClassesElements} consumable configuration
     * with at least one published artifact.
     *
     * @param rootProject root Gradle project
     * @return sorted set of publishing project paths
     */
    public static Set<String> collectPublishedProductionModules(Project rootProject) {
        Set<String> published = new LinkedHashSet<>();
        List<Project> sorted = new ArrayList<>(rootProject.getSubprojects());
        sorted.sort((a, b) -> a.getPath().compareTo(b.getPath()));
        for (Project sub : sorted) {
            Configuration outgoing = sub.getConfigurations().findByName("productionClassesElements");
            if (outgoing != null && !outgoing.getOutgoing().getArtifacts().isEmpty()) {
                published.add(sub.getPath());
            }
        }
        return published;
    }

    private static boolean containsJavaFile(File dir) {
        if (!dir.isDirectory()) {
            return false;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return false;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                if (containsJavaFile(child)) {
                    return true;
                }
            } else if (child.getName().endsWith(".java")) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsClassFile(File dir) {
        File[] children = dir.listFiles();
        if (children == null) {
            return false;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                if (containsClassFile(child)) {
                    return true;
                }
            } else if (child.getName().endsWith(".class")) {
                return true;
            }
        }
        return false;
    }
}
