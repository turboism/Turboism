package dev.turboism.bootstrap.weave;

import java.util.Optional;

/**
 * Reviewed-target admission for one verified hook: the hook's own admission source, kept as the one
 * expression that names the table it reads.
 *
 * <p>An empty result is a refusal and never an error; a resolver that cannot read the artifact may
 * throw, which surfaces as an installation failure instead of a refusal, because the host was admitted
 * and the hook could not prove otherwise.</p>
 *
 * <p>The resolver receives the launch facts rather than the bare path, so a digest-keyed family can
 * fall back to the reviewed generation admission bound through
 * {@link InstallContext#hostProfile}. It reads the artifact from those facts and adds no admission
 * of its own.</p>
 *
 * @param <T> the target/profile type the hook installs with
 */
@FunctionalInterface
public interface TargetResolver<T> {

    /**
     * @param context the launch facts for this attempt
     * @return the reviewed target for this artifact, or empty when the artifact is not admitted
     * @throws Exception when the artifact cannot be read or inspected
     */
    public Optional<T> resolve(InstallContext context) throws Exception;
}
