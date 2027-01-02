package dev.turboism.gradle.internal.boundary;

import java.io.File;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ProjectDependency;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.artifacts.result.ResolvedComponentResult;
import org.gradle.api.file.RegularFile;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;

/**
 * Serializable configuration-time snapshots of Gradle subproject metadata, declared dependencies,
 * and resolved compile classpaths for boundary verification tasks.
 */
public final class BoundaryModelSnapshots {

    /** Production dependency configuration names audited by module and plugin boundary gates. */
    public static final Set<String> PRODUCTION_DEPENDENCY_CONFIGURATIONS = Set.of(
            "api",
            "compileOnly",
            "compileOnlyApi",
            "implementation",
            "pluginShared",
            "runtimeOnly",
            "annotationProcessor");

    /** Admitted ASM group id. */
    public static final String ADMITTED_ASM_GROUP = "org.ow2." + "asm";

    private BoundaryModelSnapshots() {}

    /**
     * Returns whether a Gradle project path is a shared plugin library under {@code :plugins:shared:*}.
     *
     * @param path Gradle project path
     * @return {@code true} if shared plugin library
     */
    public static boolean isSharedPluginLibrary(String path) {
        return path.startsWith(":plugins:shared:");
    }

    /**
     * Returns whether a Gradle project path is a deployable first-party plugin.
     *
     * @param path Gradle project path
     * @return {@code true} if deployable plugin
     */
    public static boolean isDeployablePlugin(String path) {
        return path.startsWith(":plugins:") && !":plugins:shared".equals(path) && !isSharedPluginLibrary(path);
    }

    /**
     * Returns whether a subproject is a governed production module subject to module line ratchets.
     *
     * @param project Gradle subproject
     * @return {@code true} if governed production module
     */
    public static boolean isGovernedProductionModule(Project project) {
        String path = project.getPath();
        if (":runtime".equals(path)
                || ":plugins".equals(path)
                || ":plugins:shared".equals(path)
                || isDeployablePlugin(path)
                || isSharedPluginLibrary(path)
                || ":testing".equals(path)) {
            return false;
        }
        return project.file("src/main/java").isDirectory();
    }

    /**
     * Returns the configured main Java source directories for a project, falling back to
     * {@code src/main/java} when no {@link SourceSetContainer} is present.
     *
     * @param project Gradle subproject
     * @return list of main Java source directories
     */
    public static List<File> configuredMainJavaSrcDirs(Project project) {
        SourceSetContainer sourceSets = project.getExtensions().findByType(SourceSetContainer.class);
        if (sourceSets != null) {
            SourceSet main = sourceSets.findByName(SourceSet.MAIN_SOURCE_SET_NAME);
            if (main != null && !main.getJava().getSrcDirs().isEmpty()) {
                return new ArrayList<>(main.getJava().getSrcDirs());
            }
        }
        return List.of(project.file("src/main/java"));
    }

    /** Serializable snapshot of one declared Gradle dependency. */
    public static final class DeclaredDependencyEntry implements Serializable {
        private static final long serialVersionUID = 1L;

        /** Serialized configurationName field. */
        private final String configurationName;
        /** Serialized projectDependency field. */
        private final boolean projectDependency;
        /** Serialized targetProjectPath field. */
        private final String targetProjectPath;
        /** Serialized group field. */
        private final String group;
        /** Serialized name field. */
        private final String name;
        /** Serialized version field. */
        private final String version;
        /** Serialized displayIdentity field. */
        private final String displayIdentity;

        /**
         * Creates a declared dependency entry.
         *
         * @param configurationName owning configuration name
         * @param projectDependency whether this dependency is a {@link ProjectDependency}
         * @param targetProjectPath target project path when project dependency, else empty
         * @param group dependency group (may be empty)
         * @param name dependency name
         * @param version dependency version (may be empty)
         * @param displayIdentity formatted identity for error messages
         */
        public DeclaredDependencyEntry(
                String configurationName,
                boolean projectDependency,
                String targetProjectPath,
                String group,
                String name,
                String version,
                String displayIdentity) {
            this.configurationName = configurationName;
            this.projectDependency = projectDependency;
            this.targetProjectPath = targetProjectPath == null ? "" : targetProjectPath;
            this.group = group == null ? "" : group;
            this.name = name == null ? "" : name;
            this.version = version == null ? "" : version;
            this.displayIdentity = displayIdentity;
        }

        /** @return owning configuration name */
        public String configurationName() {
            return configurationName;
        }

        /** @return whether this is a project dependency */
        public boolean isProjectDependency() {
            return projectDependency;
        }

        /** @return target project path for project dependencies */
        public String targetProjectPath() {
            return targetProjectPath;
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

        /** @return external coordinate identity {@code group:name:version}, or empty if no group */
        public String externalComponentIdentity() {
            if (group.isEmpty()) {
                return "";
            }
            return group + ":" + name + ":" + version;
        }

        /** @return formatted dependency identity for error diagnostics */
        public String displayIdentity() {
            return displayIdentity;
        }
    }

    /** Serializable snapshot of one resolved component on a compileClasspath. */
    public static final class ResolvedComponentEntry implements Serializable {
        private static final long serialVersionUID = 1L;

        /** Serialized projectComponent field. */
        private final boolean projectComponent;
        /** Serialized projectPath field. */
        private final String projectPath;
        /** Serialized moduleCoordinate field. */
        private final String moduleCoordinate;
        /** Serialized displayName field. */
        private final String displayName;

        /**
         * Creates a resolved component entry.
         *
         * @param projectComponent whether the component is a {@link ProjectComponentIdentifier}
         * @param projectPath project path when project component, else empty
         * @param moduleCoordinate {@code group:module:version} when module component, else empty
         * @param displayName component display name
         */
        public ResolvedComponentEntry(
                boolean projectComponent, String projectPath, String moduleCoordinate, String displayName) {
            this.projectComponent = projectComponent;
            this.projectPath = projectPath == null ? "" : projectPath;
            this.moduleCoordinate = moduleCoordinate == null ? "" : moduleCoordinate;
            this.displayName = displayName == null ? "" : displayName;
        }

        /** @return whether this is a project component */
        public boolean isProjectComponent() {
            return projectComponent;
        }

        /** @return project path */
        public String projectPath() {
            return projectPath;
        }

        /** @return external module coordinate */
        public String moduleCoordinate() {
            return moduleCoordinate;
        }

        /** @return component display name */
        public String displayName() {
            return displayName;
        }
    }

    /** Serializable snapshot of one subproject inspected by module/plugin boundary checks. */
    public static final class ProjectBoundarySnapshot implements Serializable {
        private static final long serialVersionUID = 1L;

        /** Serialized projectPath field. */
        private final String projectPath;
        /** Serialized projectDirPath field. */
        private final String projectDirPath;
        /** Serialized governedProductionModule field. */
        private final boolean governedProductionModule;
        /** Serialized mainJavaSrcDirPaths field. */
        private final List<String> mainJavaSrcDirPaths;
        /** Serialized mainClassesDirPath field. */
        private final String mainClassesDirPath;
        /** Serialized hasCompileClasspath field. */
        private final boolean hasCompileClasspath;
        /** Serialized productionDependencies field. */
        private final List<DeclaredDependencyEntry> productionDependencies;
        /** Serialized asmDependencies field. */
        private final List<DeclaredDependencyEntry> asmDependencies;
        /** Serialized resolvedCompileComponents field. */
        private final List<ResolvedComponentEntry> resolvedCompileComponents;
        /** Serialized compileResolutionError field. */
        private final String compileResolutionError;

        /**
         * Creates a subproject boundary snapshot.
         *
         * @param projectPath Gradle project path
         * @param projectDirPath absolute path to project directory
         * @param governedProductionModule whether this is a governed production module
         * @param mainJavaSrcDirPaths absolute paths of configured main Java source directories
         * @param mainClassesDirPath absolute path of {@code build/classes/java/main}
         * @param hasCompileClasspath whether {@code compileClasspath} exists on this project
         * @param productionDependencies declared dependencies in production configurations
         * @param asmDependencies declared ASM dependencies across all configurations
         * @param resolvedCompileComponents resolved components from {@code compileClasspath}
         * @param compileResolutionError resolution failure message, or empty if resolved cleanly
         */
        public ProjectBoundarySnapshot(
                String projectPath,
                String projectDirPath,
                boolean governedProductionModule,
                List<String> mainJavaSrcDirPaths,
                String mainClassesDirPath,
                boolean hasCompileClasspath,
                List<DeclaredDependencyEntry> productionDependencies,
                List<DeclaredDependencyEntry> asmDependencies,
                List<ResolvedComponentEntry> resolvedCompileComponents,
                String compileResolutionError) {
            this.projectPath = projectPath;
            this.projectDirPath = projectDirPath;
            this.governedProductionModule = governedProductionModule;
            this.mainJavaSrcDirPaths = Collections.unmodifiableList(new ArrayList<>(mainJavaSrcDirPaths));
            this.mainClassesDirPath = mainClassesDirPath;
            this.hasCompileClasspath = hasCompileClasspath;
            this.productionDependencies = Collections.unmodifiableList(new ArrayList<>(productionDependencies));
            this.asmDependencies = Collections.unmodifiableList(new ArrayList<>(asmDependencies));
            this.resolvedCompileComponents = Collections.unmodifiableList(new ArrayList<>(resolvedCompileComponents));
            this.compileResolutionError = compileResolutionError == null ? "" : compileResolutionError;
        }

        /** @return Gradle project path */
        public String projectPath() {
            return projectPath;
        }

        /** @return absolute path to project directory */
        public String projectDirPath() {
            return projectDirPath;
        }

        /** @return whether this is a governed production module */
        public boolean isGovernedProductionModule() {
            return governedProductionModule;
        }

        /** @return configured main Java source directory paths */
        public List<String> mainJavaSrcDirPaths() {
            return mainJavaSrcDirPaths;
        }

        /** @return compiled main classes directory path */
        public String mainClassesDirPath() {
            return mainClassesDirPath;
        }

        /** @return whether {@code compileClasspath} exists */
        public boolean hasCompileClasspath() {
            return hasCompileClasspath;
        }

        /** @return declared dependencies in production configurations */
        public List<DeclaredDependencyEntry> productionDependencies() {
            return productionDependencies;
        }

        /** @return declared ASM dependencies across all configurations */
        public List<DeclaredDependencyEntry> asmDependencies() {
            return asmDependencies;
        }

        /** @return resolved components from {@code compileClasspath} */
        public List<ResolvedComponentEntry> resolvedCompileComponents() {
            return resolvedCompileComponents;
        }

        /** @return resolution failure message, or empty */
        public String compileResolutionError() {
            return compileResolutionError;
        }
    }

    /** Serializable entry pairing a plugin project path with its descriptor and JAR paths. */
    public static final class PluginPermissionAuditEntry implements Serializable {
        private static final long serialVersionUID = 1L;

        /** Serialized projectPath field. */
        private final String projectPath;
        /** Serialized descriptorFilePath field. */
        private final String descriptorFilePath;
        /** Serialized jarFilePath field. */
        private final String jarFilePath;

        /**
         * Creates a plugin permission audit entry.
         *
         * @param projectPath Gradle project path
         * @param descriptorFilePath absolute path to {@code plugin.json}
         * @param jarFilePath absolute path to the built plugin JAR
         */
        public PluginPermissionAuditEntry(String projectPath, String descriptorFilePath, String jarFilePath) {
            this.projectPath = projectPath;
            this.descriptorFilePath = descriptorFilePath;
            this.jarFilePath = jarFilePath;
        }

        /** @return Gradle project path */
        public String projectPath() {
            return projectPath;
        }

        /** @return absolute path to {@code plugin.json} */
        public String descriptorFilePath() {
            return descriptorFilePath;
        }

        /** @return absolute path to built plugin JAR */
        public String jarFilePath() {
            return jarFilePath;
        }
    }

    /**
     * Collects serializable boundary snapshots for all subprojects of {@code rootProject}.
     *
     * @param rootProject root Gradle project
     * @return sorted list of subproject boundary snapshots
     */
    public static List<ProjectBoundarySnapshot> collectSubprojectSnapshots(Project rootProject) {
        List<Project> subprojects = new ArrayList<>(rootProject.getSubprojects());
        subprojects.sort((a, b) -> a.getPath().compareTo(b.getPath()));
        List<ProjectBoundarySnapshot> snapshots = new ArrayList<>(subprojects.size());
        for (Project subproject : subprojects) {
            snapshots.add(snapshotProject(subproject));
        }
        return snapshots;
    }

    /**
     * Collects serializable permission-audit entries for deployable plugins.
     *
     * @param pluginJars map of plugin projects to their JAR file providers
     * @return list of permission audit entries
     */
    public static List<PluginPermissionAuditEntry> collectPermissionAuditEntries(
            Map<Project, Provider<RegularFile>> pluginJars) {
        List<PluginPermissionAuditEntry> entries = new ArrayList<>(pluginJars.size());
        List<Project> sorted = new ArrayList<>(pluginJars.keySet());
        sorted.sort((a, b) -> a.getPath().compareTo(b.getPath()));
        for (Project plugin : sorted) {
            File descriptor = plugin.file("src/main/resources/META-INF/turboism/plugin.json");
            File jarFile = pluginJars.get(plugin).get().getAsFile();
            entries.add(new PluginPermissionAuditEntry(
                    plugin.getPath(), descriptor.getAbsolutePath(), jarFile.getAbsolutePath()));
        }
        return entries;
    }

    /**
     * Captures a serializable boundary snapshot for a single Gradle subproject.
     *
     * @param subproject subproject to snapshot
     * @return serializable boundary snapshot
     */
    public static ProjectBoundarySnapshot snapshotProject(Project subproject) {
        List<String> srcDirPaths = new ArrayList<>();
        for (File dir : configuredMainJavaSrcDirs(subproject)) {
            srcDirPaths.add(dir.getAbsolutePath());
        }
        String classesDirPath = subproject
                .getLayout()
                .getBuildDirectory()
                .dir("classes/java/main")
                .get()
                .getAsFile()
                .getAbsolutePath();

        List<DeclaredDependencyEntry> prodDeps = new ArrayList<>();
        List<DeclaredDependencyEntry> asmDeps = new ArrayList<>();
        for (Configuration configuration : subproject.getConfigurations()) {
            boolean isProd = PRODUCTION_DEPENDENCY_CONFIGURATIONS.contains(configuration.getName());
            for (Dependency dependency : configuration.getDependencies()) {
                DeclaredDependencyEntry entry = toDeclaredEntry(configuration.getName(), dependency);
                if (isProd) {
                    prodDeps.add(entry);
                }
                if (ADMITTED_ASM_GROUP.equals(dependency.getGroup())) {
                    asmDeps.add(entry);
                }
            }
        }

        Configuration compileClasspath = subproject.getConfigurations().findByName("compileClasspath");
        boolean hasCompileClasspath = compileClasspath != null;
        List<ResolvedComponentEntry> resolvedComponents = new ArrayList<>();
        String resolutionError = "";
        if (compileClasspath != null && needsCompileResolution(subproject.getPath())) {
            try {
                for (ResolvedComponentResult component :
                        compileClasspath.getIncoming().getResolutionResult().getAllComponents()) {
                    ComponentIdentifier id = component.getId();
                    if (id instanceof ProjectComponentIdentifier projectId) {
                        resolvedComponents.add(
                                new ResolvedComponentEntry(true, projectId.getProjectPath(), "", id.getDisplayName()));
                    } else if (id instanceof ModuleComponentIdentifier moduleId) {
                        String coord = moduleId.getGroup() + ":" + moduleId.getModule() + ":" + moduleId.getVersion();
                        resolvedComponents.add(new ResolvedComponentEntry(false, "", coord, id.getDisplayName()));
                    } else {
                        resolvedComponents.add(new ResolvedComponentEntry(false, "", "", id.getDisplayName()));
                    }
                }
            } catch (Exception failure) {
                resolutionError = failure.getMessage() == null ? failure.toString() : failure.getMessage();
            }
        }

        return new ProjectBoundarySnapshot(
                subproject.getPath(),
                subproject.getProjectDir().getAbsolutePath(),
                isGovernedProductionModule(subproject),
                srcDirPaths,
                classesDirPath,
                hasCompileClasspath,
                prodDeps,
                asmDeps,
                resolvedComponents,
                resolutionError);
    }

    private static boolean needsCompileResolution(String path) {
        return ":sdk".equals(path)
                || ":core-contract".equals(path)
                || ":persistence-core".equals(path)
                || ":compatibility-policy".equals(path)
                || ":bootstrap".equals(path)
                || ":event-processor".equals(path)
                || ":runtime".equals(path)
                || ":plugins:shared".equals(path)
                || isSharedPluginLibrary(path)
                || isDeployablePlugin(path);
    }

    private static DeclaredDependencyEntry toDeclaredEntry(String configName, Dependency dependency) {
        String display = dependency.getClass().getSimpleName() + "("
                + (dependency.getGroup() == null ? "<no-group>" : dependency.getGroup()) + ":"
                + dependency.getName() + ":"
                + (dependency.getVersion() == null ? "<no-version>" : dependency.getVersion()) + ")";
        if (dependency instanceof ProjectDependency projectDependency) {
            return new DeclaredDependencyEntry(
                    configName,
                    true,
                    projectDependency.getDependencyProject().getPath(),
                    dependency.getGroup(),
                    dependency.getName(),
                    dependency.getVersion(),
                    display);
        }
        return new DeclaredDependencyEntry(
                configName, false, "", dependency.getGroup(), dependency.getName(), dependency.getVersion(), display);
    }
}
