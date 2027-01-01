package dev.turboism.adapter.cubism.command;

import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.HashMap;
import java.util.Objects;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Shared synchronous builder for non-interactive {@code .can3} animation deserialization contexts
 * ({@code UUSerialize.readXml} {@code clientProperty} map) and archive {@code fileFormatVersion}
 * extraction.
 *
 * <p>All host types, methods, and property keys are resolved strictly through externalized verified
 * selectors so no obfuscated host symbol or property key literal is ever hardcoded in Java.</p>
 */
final class AnimationDeserializeContextSupport {

    static final String ANIMATION_FILE_RESOLVER_CREATE = "cubism.editor-command.file.animation.file-resolver.create";
    static final String ANIMATION_FILE_RESOLVER_COMPANION =
            "cubism.editor-command.file.animation.file-resolver.companion";
    static final String ANIMATION_FILE_RESOLVER_KEY = "cubism.editor-command.file.animation.file-resolver.key";
    static final String ANIMATION_FILE_RESOLVER_SET_SAVED_FILE =
            "cubism.editor-command.file.animation.file-resolver.set-saved-file";
    static final String ANIMATION_FILE_RESOLVER_SET_CURRENT_FILE =
            "cubism.editor-command.file.animation.file-resolver.set-current-file";
    static final String ANIMATION_FILE_RESOLVER_SET_SKIP_ALL =
            "cubism.editor-command.file.animation.file-resolver.set-skip-all";
    static final String ANIMATION_FILE_RESOLVER_SET_INTERACTIVE =
            "cubism.editor-command.file.animation.file-resolver.set-interactive";
    static final String ANIMATION_SETUP = "cubism.editor-command.file.animation.setup";
    static final String ANIMATION_VERIFY_DEFAULT = "cubism.editor-command.file.animation.verify-default";

    private AnimationDeserializeContextSupport() {}

    static boolean hasRequiredAliases(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        return resolver.hasAlias(ANIMATION_FILE_RESOLVER_CREATE)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_COMPANION)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_KEY)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_SET_SAVED_FILE)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_SET_CURRENT_FILE)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_SET_SKIP_ALL)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_SET_INTERACTIVE)
                && resolver.hasAlias(ANIMATION_SETUP);
    }

    static HashMap<Object, Object> buildClientProperty(
            final GeneratedCommandCallSites callSites, final File sourceFile) {
        Objects.requireNonNull(callSites, "callSites");
        return buildClientProperty(
                callSites.fileAnimationFileResolverCompanionStaticField(),
                callSites.fileAnimationFileResolverKey(),
                callSites.fileAnimationFileResolverCreate(),
                callSites.fileAnimationFileResolverSetSkipAll(),
                callSites.fileAnimationFileResolverSetInteractive(),
                callSites.fileAnimationFileResolverSetSavedFile(),
                callSites.fileAnimationFileResolverSetCurrentFile(),
                sourceFile);
    }

    static HashMap<Object, Object> buildClientProperty(
            final GeneratedSceneImportCallSites importSites, final File sourceFile) {
        Objects.requireNonNull(importSites, "importSites");
        return buildClientProperty(
                importSites.animationFileResolverCompanion(),
                importSites.animationFileResolverKey(),
                importSites.animationFileResolverCreate(),
                importSites.animationFileResolverSetSkipAll(),
                importSites.animationFileResolverSetInteractive(),
                importSites.animationFileResolverSetSavedFile(),
                importSites.animationFileResolverSetCurrentFile(),
                sourceFile);
    }

    static void setupAnimation(final GeneratedCommandCallSites callSites, final Object animation) {
        Objects.requireNonNull(callSites, "callSites");
        Objects.requireNonNull(animation, "animation");
        callSites.fileAnimationSetup().invoke(animation);
    }

    static void setupAnimation(final GeneratedSceneImportCallSites importSites, final Object animation) {
        Objects.requireNonNull(importSites, "importSites");
        Objects.requireNonNull(animation, "animation");
        importSites.animationSetup().invoke(animation);
    }

    private static HashMap<Object, Object> buildClientProperty(
            final VerifiedFieldHandle companionField,
            final VerifiedMethodCallSite keyMethod,
            final VerifiedConstructorCallSite resolverCtor,
            final VerifiedMethodCallSite setSkipAllMethod,
            final VerifiedMethodCallSite setInteractiveMethod,
            final VerifiedMethodCallSite setSavedFileMethod,
            final VerifiedMethodCallSite setCurrentFileMethod,
            final File sourceFile) {
        final Object companion = companionField.readStatic();
        if (companion == null) {
            throw new IllegalStateException("Animation file resolver companion returned null");
        }
        final Object rawKey = keyMethod.invoke(companion);
        if (!(rawKey instanceof String resolverKey) || resolverKey.isBlank()) {
            throw new IllegalStateException("Animation file resolver key was null or blank");
        }
        final Object fileResolver = resolverCtor.construct();
        if (fileResolver == null) {
            throw new IllegalStateException("Animation file resolver constructor returned null");
        }
        // Configure non-interactive resolution: skip recovery prompts and disable interactive mode.
        setSkipAllMethod.invoke(fileResolver, Boolean.TRUE);
        setInteractiveMethod.invoke(fileResolver, Boolean.FALSE);
        if (sourceFile != null) {
            setSavedFileMethod.invoke(fileResolver, sourceFile);
            setCurrentFileMethod.invoke(fileResolver, sourceFile);
        }
        final HashMap<Object, Object> clientProperty = new HashMap<>(2);
        clientProperty.put(resolverKey, fileResolver);
        return clientProperty;
    }

    static long parseXmlRootBuildVersion(final byte[] xmlBytes, final String versionAttrKey) {
        final XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, Boolean.FALSE);
        XMLStreamReader xmlReader = null;
        try {
            xmlReader = factory.createXMLStreamReader(new ByteArrayInputStream(xmlBytes));
            while (xmlReader.hasNext()) {
                if (xmlReader.next() == XMLStreamConstants.START_ELEMENT) {
                    final String rawValue = xmlReader.getAttributeValue(null, versionAttrKey);
                    if (rawValue == null || rawValue.isBlank()) {
                        return -1L;
                    }
                    final long parsed = Long.parseLong(rawValue.trim());
                    return parsed >= 0L ? parsed : -1L;
                }
            }
            return -1L;
        } catch (XMLStreamException | NumberFormatException ignored) {
            return -1L;
        } finally {
            if (xmlReader != null) {
                try {
                    xmlReader.close();
                } catch (XMLStreamException ignored) {
                    // Best-effort StAX reader close.
                }
            }
        }
    }
}
