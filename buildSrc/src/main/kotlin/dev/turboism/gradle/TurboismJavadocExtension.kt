package dev.turboism.gradle

import javax.inject.Inject
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property

/**
 * Auditable module-level Javadoc doclint configuration for projects applying
 * `turboism.java-conventions`.
 *
 * All modules default to `-Xdoclint:all` and `-Xwerror`. Only `:runtime` may narrow
 * [doclintProfile] during its documented subdomain Javadoc burn-down transition, and must record a
 * non-blank [doclintTransitionReason].
 */
abstract class TurboismJavadocExtension @Inject constructor(objects: ObjectFactory) {
    /** Doclint profile passed as `-Xdoclint:<profile>` to Gradle `Javadoc` tasks. */
    val doclintProfile: Property<String> = objects.property(String::class.java).convention("all")

    /** Mandatory rationale when [doclintProfile] is narrowed from `"all"`. */
    val doclintTransitionReason: Property<String> = objects.property(String::class.java)
}
