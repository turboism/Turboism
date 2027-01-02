package dev.turboism.adapter.cubism.filechooser;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.FileChooserHistoryVerificationManifest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Exact reviewed file-chooser selectors for supported Cubism Editor artifacts.
 *
 * <p>The selectors are backed by {@link FileChooserHistoryVerificationManifest} (promoted from
 * the legacy {@code stable.cubism.hook.FileChooser} DRAFT entry to {@code VERIFIED_STATIC} across
 * all reviewed Cubism Editor releases) together with the reviewed {@code file-chooser-history}
 * target-class table.</p>
 *
 * @param hostVersion the host version
 * @param saveDialogMethods the save dialog methods
 * @param exportContextClassNames the export context class names
 */
public record FileChooserHistoryHostProfile(
        String hostVersion, List<SaveDialogMethod> saveDialogMethods, List<String> exportContextClassNames) {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_DIALOG_SAVE_METHOD = hostSymbol("dialogSaveMethod");

    private static final String TABLE = "file-chooser-history";
    private static final String DIALOG_CLASS_VALUE = "dialogClass";
    private static final String EXPORT_CONTEXT_VALUE = "exportContextClass";

    private static final String FILE_CHOOSER_CLASS = singleFileChooserClass();
    private static final String EXPORTER_CONTEXT_CLASS = hostSymbol("exporterContextClass");

    private static final SaveDialogMethod GENERIC_DIALOG_METHOD =
            new SaveDialogMethod(hostSymbol("genericDialogMethod"), "(Ljava/awt/Component;Z)Ljava/io/File;");

    private static List<SaveDialogMethod> saveDialogMethods(final String dialogClass) {
        return List.of(
                new SaveDialogMethod(
                        HOST_DIALOG_SAVE_METHOD, "(Lcom/live2d/ui/window/" + dialogClass + ";)Ljava/io/File;"),
                GENERIC_DIALOG_METHOD);
    }

    /**
     * The one dialog class the transformer scopes to. The table repeats it for every reviewed
     * version so a generation that renames the chooser cannot be missed by a version that names
     * only its own class; a table that names more than one class is a broken hook contract.
     */
    private static String singleFileChooserClass() {
        final Set<String> classes = new LinkedHashSet<>();
        TargetClassTable.load(TABLE).values().forEach(classes::addAll);
        if (classes.size() != 1) {
            throw new IllegalStateException(
                    "target class table '" + TABLE + "' must name exactly one file-chooser class");
        }
        return classes.iterator().next();
    }

    /**
     * Creates a new {@code FileChooserHistoryHostProfile} instance.
     *
     * @param hostVersion the host version
     * @param saveDialogMethods the save dialog methods
     * @param exportContextClassNames the export context class names
     */
    public FileChooserHistoryHostProfile {
        hostVersion = Requirements.text(hostVersion, "hostVersion");
        saveDialogMethods = List.copyOf(Objects.requireNonNull(saveDialogMethods, "saveDialogMethods"));
        exportContextClassNames =
                List.copyOf(Objects.requireNonNull(exportContextClassNames, "exportContextClassNames"));
        if (saveDialogMethods.isEmpty()) {
            throw new IllegalArgumentException("saveDialogMethods must not be empty");
        }
        if (exportContextClassNames.isEmpty()) {
            throw new IllegalArgumentException("exportContextClassNames must not be empty");
        }
    }

    /**
     * Internal name of the FileChooser host class.
     *
     * @return the file chooser class internal name
     */
    public String fileChooserClassInternalName() {
        return FILE_CHOOSER_CLASS;
    }

    /**
     * Resolves the reviewed selector set for a host artifact.
     *
     * <p>Only the exact reviewed Cubism builds are recognised. They share the save-dialog
     * method bindings and differ in the chooser dialog class and the app-controller
     * export-context class name.
     * Any other artifact yields empty, which is the fail-closed signal that the file-chooser hook
     * must not be installed against an unreviewed host.
     *
     * @param artifact digest of the host jar actually loaded
     * @return the matching profile, or empty when the artifact is not a reviewed build
     * @throws NullPointerException if {@code artifact} is {@code null}
     */
    public static Optional<FileChooserHistoryHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return FileChooserHistoryVerificationManifest.versionForArtifact(artifact)
                .flatMap(FileChooserHistoryHostProfile::forReviewedVersion);
    }

    /**
     * Resolves the reviewed selector tuple by declared reviewed generation for
     * a compatibility host that bound its declared version.
     *
     * <p>The save-dialog family and the export-context class vary by generation, so both come
     * from the {@code file-chooser-history} target-class table. A version the table does not
     * declare fails closed instead of falling back to another generation's selectors.</p>
     *
     * @param cubismVersion host-declared reviewed version
     * @return the matching profile, or empty for any unreviewed version
     */
    public static Optional<FileChooserHistoryHostProfile> forReviewedVersion(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        if (!FileChooserHistoryVerificationManifest.reviewedCubismVersions().contains(cubismVersion)) {
            return Optional.empty();
        }
        return Optional.of(new FileChooserHistoryHostProfile(
                cubismVersion,
                saveDialogMethods(TargetClassTable.value(TABLE, cubismVersion, DIALOG_CLASS_VALUE)),
                List.of(EXPORTER_CONTEXT_CLASS, TargetClassTable.value(TABLE, cubismVersion, EXPORT_CONTEXT_VALUE))));
    }

    /**
     * One save-dialog method binding: name + descriptor (identical across versions).
     *
     * @param name the name
     * @param descriptor the descriptor
     */
    public record SaveDialogMethod(String name, String descriptor) {
        /**
         * Creates a new {@code SaveDialogMethod} instance.
         *
         * @param name the name
         * @param descriptor the descriptor
         */
        public SaveDialogMethod {
            name = Requirements.text(name, "name");
            descriptor = Requirements.text(descriptor, "descriptor");
        }
    }
}
