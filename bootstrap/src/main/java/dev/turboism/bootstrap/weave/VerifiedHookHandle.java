package dev.turboism.bootstrap.weave;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Owns the bind-once, weave-once, restore-once slot that every reference-attested installer repeated.
 *
 * <p>A handle holds at most one {@link VerifiedInstall} for the lifetime of one installer instance.
 * The first {@code install*} call performs the weave, and every later call returns without weaving
 * again, so a repeated startup pass cannot register a second transformer. The installer supplies the
 * refusal it throws when the host is not admitted, because each hook keeps its own exception type and
 * message.</p>
 *
 * <p>The holder owns the closing order: {@link #close()} removes the weave through
 * {@link VerifiedInstall#close()} at most once per bound handle, and {@link #restored()} stays readable
 * afterwards so a hook can publish its restoration verdict in the same report line.</p>
 *
 * <p>Every method that reads or writes the bound handle shares one monitor, so a close that races an
 * install observes either the whole weave or no weave at all. The second install call of a bound
 * handle is a no-op instead of a second weave, which is what makes a repeated phase pass harmless.</p>
 *
 * @param <T> the target/profile type the hook installs with
 */
public final class VerifiedHookHandle<T> {

    private final Supplier<RuntimeException> refusal;
    private VerifiedInstall<T> hook;

    /**
     * @param refusal creates the exception an installer throws when its own admission gate refused the
     *     host; the supplier runs only on that path, so the message stays lazily built
     */
    public VerifiedHookHandle(final Supplier<RuntimeException> refusal) {
        this.refusal = Objects.requireNonNull(refusal, "refusal");
    }

    /**
     * Installs the weave of {@code attempt} unless this handle already holds one.
     *
     * @param attempt performs the bind and the weave, typically {@code VerifiedInstall.install(spec, context)}
     * @throws Exception when the host is admitted but the weave fails, or when the host is refused and
     *     the installer's refusal supplier throws
     */
    public synchronized void installOnce(final AttemptSource<T> attempt) throws Exception {
        if (hook != null) {
            return;
        }
        hook = require(attempt);
    }

    /**
     * Binds the weave of {@code attempt} unless this handle already holds one, then re-proves it.
     *
     * <p>A hook that must publish side effects before the weave uses this entry point: the bound handle
     * survives a failed weave, so the close that follows still proves the restoration.</p>
     *
     * @param attempt performs the bind only, typically {@code VerifiedInstall.bind(spec, context)}
     * @throws Exception when the bind or the weave fails, or when the host is refused and the
     *     installer's refusal supplier throws
     */
    public synchronized void installOnceWoven(final AttemptSource<T> attempt) throws Exception {
        if (hook == null) {
            hook = require(attempt);
        }
        if (WeaveDeferral.current() == null) {
            hook.weave();
        } else {
            WeaveDeferral.defer(hook);
        }
    }

    /**
     * @return the bound handle, or {@code null} when this installer never bound one
     */
    public synchronized VerifiedInstall<T> get() {
        return hook;
    }

    /**
     * @return whether this handle holds a weave, readable by a hook that reports its own close line
     */
    public synchronized boolean bound() {
        return hook != null;
    }

    /**
     * @return whether the bound weave was restored to the original host definition; {@code false} when
     *     this installer never bound one, and readable after {@link #close()}
     */
    public synchronized boolean restored() {
        return hook != null && hook.restored();
    }

    /**
     * Closes the bound weave. A handle that never bound one closes as a no-op, so a startup pass that
     * refused the hook costs no cleanup.
     */
    public synchronized void close() {
        if (hook != null) {
            hook.close();
        }
    }

    private VerifiedInstall<T> require(final AttemptSource<T> attempt) throws Exception {
        if (attempt.attempt() instanceof VerifiedInstall.Attempt.Installed<T> installed) {
            return installed.hook();
        }
        throw refusal.get();
    }

    /** Performs the bind and, for a weaving source, the weave of one install attempt. */
    @FunctionalInterface
    public interface AttemptSource<T> {

        /**
         * @return the attempted handle, or the refusal code of an unadmitted host
         * @throws Exception when the artifact cannot be read, the bridge cannot be built, or the
         *     attempt weaves and the weave fails
         */
        public VerifiedInstall.Attempt<T> attempt() throws Exception;
    }
}
