package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * One validated Cubism runtime animation JSON asset ready for packaging or writing.
 *
 * @param fileName safe relative filename ending with {@link RuntimeAnimationAssetKind#suffix()}
 * @param kind runtime asset format kind
 * @param jsonContent validated UTF-8 JSON document text
 */
@CubismEditor
public record RuntimeAnimationAsset(String fileName, RuntimeAnimationAssetKind kind, String jsonContent) {

    /**
     * Creates a new {@code RuntimeAnimationAsset} instance.
     *
     * @param fileName the file name
     * @param kind the kind
     * @param jsonContent the JSON content
     */
    public RuntimeAnimationAsset {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(jsonContent, "jsonContent");
        final String trimmedName = fileName.strip();
        if (trimmedName.isEmpty()
                || trimmedName.contains("/")
                || trimmedName.contains("\\")
                || trimmedName.contains("..")
                || trimmedName.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("fileName must be a safe single filename");
        }
        if (!trimmedName.endsWith(kind.suffix())) {
            throw new IllegalArgumentException("fileName must end with " + kind.suffix());
        }
        if (jsonContent.isBlank()) {
            throw new IllegalArgumentException("jsonContent must not be blank");
        }
        fileName = trimmedName;
    }
}
