package dev.turboism.mapping.verification.contract;

import java.util.Set;

/**
 * Zero-dependency host class naming predicates shared by boot-classpath loaders
 * ({@link ReviewedResourceTable}, {@link HostBindingTable}) and build-time schema validators
 * ({@code HostTableValidator}).
 */
public final class HostClassNameRules {

    private static final String LIVE2D_INTERNAL_PREFIX = "com/live2d/";
    private static final Set<String> NON_OBFUSCATED_SHORT_PACKAGES = Set.of("ui", "gl", "id", "io", "jp");
    private static final String[] NON_HOST_LIBRARY_PREFIXES = {
        "java/", "javax/", "kotlin/", "org/", "com/jogamp/", "dev/turboism/"
    };

    private HostClassNameRules() {}

    /**
     * Returns whether an internal JVM class name belongs to the {@code com/live2d/} host namespace.
     *
     * @param internalName internal slash-separated JVM class name
     * @return {@code true} if {@code internalName} starts with {@code com/live2d/}
     */
    public static boolean isLive2dHostClassName(final String internalName) {
        return internalName != null && internalName.startsWith(LIVE2D_INTERNAL_PREFIX);
    }

    /**
     * Returns whether an internal JVM class name contains an obfuscated short class or package segment.
     *
     * @param internalName internal slash-separated JVM class name
     * @return {@code true} if the class name matches the obfuscated naming heuristic
     */
    public static boolean isObfuscatedClassName(final String internalName) {
        if (internalName == null || internalName.isEmpty()) {
            return false;
        }
        for (final String prefix : NON_HOST_LIBRARY_PREFIXES) {
            if (internalName.startsWith(prefix)) {
                return false;
            }
        }
        final String[] parts = internalName.split("/");
        if (parts.length == 0) {
            return false;
        }
        final String last = parts[parts.length - 1];
        for (final String seg : last.split("\\$")) {
            if (seg.length() <= 2 && isAllAsciiLetters(seg)) {
                return true;
            }
        }
        for (int i = 0; i < parts.length - 1; i++) {
            final String pkg = parts[i];
            if (pkg.length() <= 2 && isAllAsciiLetters(pkg) && !NON_OBFUSCATED_SHORT_PACKAGES.contains(pkg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether an internal JVM class name must be referenced through a canonical
     * {@code @symbolId} in {@code host-class-catalog.json}.
     *
     * @param internalName internal slash-separated JVM class name
     * @return {@code true} if {@code internalName} is a {@code com/live2d/*} class or an obfuscated class
     */
    public static boolean requiresCatalogSymbol(final String internalName) {
        return isLive2dHostClassName(internalName) || isObfuscatedClassName(internalName);
    }

    private static boolean isAllAsciiLetters(final String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) {
                return false;
            }
        }
        return true;
    }
}
