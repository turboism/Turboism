package dev.turboism.bootstrap;

import dev.turboism.core.reflect.HostClassCache;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;

/**
 * Reference-byte and attestation access for one install attempt: the routine opens the artifact once
 * and every target takes its official bytes from there, so a hook can never weave a class whose loader
 * or code source does not match the artifact that admitted it.
 */
public final class WeaveSource {

    private final String feature;
    private final InstallContext context;
    private final JarFile jar;
    private final List<Class<?>> loaded = new ArrayList<>();

    /**
     * Creates a new {@code WeaveSource} instance.
     *
     * @param feature the feature
     * @param context the context
     * @param jar the jar
     */
    public WeaveSource(final String feature, final InstallContext context, final JarFile jar) {
        this.feature = feature;
        this.context = context;
        this.jar = jar;
    }

    /** @return the located host artifact this install is verified against */
    public Path artifact() {
        return context.artifact();
    }

    /** @return the host class loader the woven classes are defined by */
    public ClassLoader loader() {
        return context.hostLoader();
    }

    /**
     * @return the instrumentation this attempt registers through, for a hook whose reviewed-target
     *     expression must read the loaded bytes of a dependency class
     */
    public Instrumentation instrumentation() {
        return context.instrumentation();
    }

    /**
     * Loads one host class without initializing it and attests its loader and code source.
     *
     * @param internalName the class's internal name, such as {@code com/live2d/...}
     * @return the attested class
     * @throws Exception when the class cannot be loaded or does not belong to the artifact/loader
     */
    public Class<?> load(final String internalName) throws Exception {
        final Class<?> type = HostClassCache.load(
                context.hostLoader(), VerifiedHookInstallerSupport.toBinaryName(internalName), false);
        VerifiedHookInstallerSupport.attestClassSource(
                type, context.hostLoader(), context.artifact(), feature + " host loader or artifact mismatch");
        loaded.add(type);
        return type;
    }

    /** @return all host classes loaded through {@link #load(String)} during this preparation */
    List<Class<?>> loadedClasses() {
        return List.copyOf(loaded);
    }

    /**
     * @param type an attested host class
     * @return its official bytes, read from the artifact that admitted the hook
     * @throws Exception when the artifact does not contain the class entry
     */
    public byte[] referenceBytes(final Class<?> type) throws Exception {
        return VerifiedHookInstallerSupport.readReferenceBytes(jar, type);
    }
}
