package dev.turboism.ui.resource;

import java.nio.file.Path;
import java.util.Objects;

/** Uses the host integrity checks for previews without a running editor. */
public final class NativeIconPreview {
    private static final String JAR_ENV = "TURBOISM_PREVIEW_CUBISM_JAR";
    private static final String VERSION_ENV = "TURBOISM_PREVIEW_CUBISM_VERSION";
    private static final int STANDARD_SCALE = 100;

    private NativeIconPreview() {}

    public static RuntimeUiResourceService open() {
        final String version = Objects.requireNonNull(System.getenv(VERSION_ENV), VERSION_ENV);
        final Path jar = Path.of(Objects.requireNonNull(System.getenv(JAR_ENV), JAR_ENV));
        return new RuntimeUiResourceService(
                CubismNativeIconResolver.preloadArtifact(version, jar), NativeIconVariant.Theme.DARK, STANDARD_SCALE);
    }
}
