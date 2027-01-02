package dev.turboism.adapter.host;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;

/**
 * Immutable bundle of resolved domain-scoped editor command slice resolvers for
 * {@link VerifiedHostAdapterConnector}.
 *
 * <p>Each field is independently optional ({@code null} when its slice was not admitted
 * or failed closed during wiring), so a failure in one command domain never degrades
 * the other three domains or the base top-menu/file-command slices.</p>
 *
 * @param modeling resolver for {@code editor-command-modeling}, or {@code null} when unavailable
 * @param animation resolver for {@code editor-command-animation}, or {@code null} when unavailable
 * @param export resolver for {@code editor-command-export}, or {@code null} when unavailable
 * @param extended resolver for {@code editor-command-extended}, or {@code null} when unavailable
 */
record EditorCommandResolvers(
        VerifiedMemberResolver modeling,
        VerifiedMemberResolver animation,
        VerifiedMemberResolver export,
        VerifiedMemberResolver extended) {

    private static final EditorCommandResolvers EMPTY = new EditorCommandResolvers(null, null, null, null);

    static EditorCommandResolvers empty() {
        return EMPTY;
    }

    boolean hasAny() {
        return modeling != null || animation != null || export != null || extended != null;
    }
}
