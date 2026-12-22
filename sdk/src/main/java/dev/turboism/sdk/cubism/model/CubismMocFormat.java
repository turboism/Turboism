package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Target MOC3 binary format version for official Cubism Editor export.
 *
 * <p>Older formats ({@link #V3_00_00} through {@link #V5_00_00}) are available across all supported
 * Cubism 5.x hosts, while {@link #V5_03_00} is available only on hosts that expose the MOC3 v5.3
 * export format.</p>
 */
@CubismEditor
public enum CubismMocFormat {
    /** MOC3 format v3.0. */
    V3_00_00,
    /** MOC3 format v3.3. */
    V3_03_00,
    /** MOC3 format v4.0. */
    V4_00_00,
    /** MOC3 format v4.2. */
    V4_02_00,
    /** MOC3 format v5.0. */
    V5_00_00,
    /** MOC3 format v5.3. */
    V5_03_00
}
