package dev.turboism.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link RuntimeJavadocSubdomains}. */
class RuntimeJavadocSubdomainsTest {

    @Test
    void parsesZeroAndNonZeroSubdomains() {
        RuntimeJavadocSubdomains parsed = RuntimeJavadocSubdomains.parse("""
                RUNTIME_JAVADOC_NAMED_SUBDOMAINS = (
                    "adapter",
                    "runtime",
                    "script",
                )
                JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
                    "adapter": 10,
                    "runtime": 0,
                    "script": 0,
                    "other": 5,
                }
                JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
                    "adapter": 20,
                    "runtime": 0,
                    "script": 0,
                    "other": 0,
                }
                JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
                    "adapter": 30,
                    "runtime": 0,
                    "script": 0,
                    "other": 0,
                }
                """);

        assertEquals(List.of("runtime", "script"), parsed.zeroBacklogNamedSubdomains());
        assertEquals(List.of("adapter"), parsed.nonZeroNamedSubdomains());
        assertFalse(parsed.otherSubdomainZeroBacklog());
        assertTrue(parsed.hasZeroBacklogSubdomains());
    }

    @Test
    void detectsZeroBacklogOtherSubdomain() {
        RuntimeJavadocSubdomains parsed = RuntimeJavadocSubdomains.parse("""
                RUNTIME_JAVADOC_NAMED_SUBDOMAINS = ("adapter", "runtime")
                JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
                    "adapter": 1,
                    "runtime": 0,
                    "other": 0,
                }
                JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
                    "adapter": 0,
                    "runtime": 0,
                    "other": 0,
                }
                JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
                    "adapter": 0,
                    "runtime": 0,
                    "other": 0,
                }
                """);

        assertEquals(List.of("runtime"), parsed.zeroBacklogNamedSubdomains());
        assertEquals(List.of("adapter"), parsed.nonZeroNamedSubdomains());
        assertTrue(parsed.otherSubdomainZeroBacklog());
    }

    @Test
    void failsClosedWhenSubdomainIsMissingFromAnyMap() {
        assertThrows(GradleException.class, () -> RuntimeJavadocSubdomains.parse("""
                        RUNTIME_JAVADOC_NAMED_SUBDOMAINS = ("runtime", "script")
                        JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
                            "runtime": 0,
                            "script": 0,
                            "other": 0,
                        }
                        JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
                            "runtime": 0,
                            "other": 0,
                        }
                        JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
                            "runtime": 0,
                            "script": 0,
                            "other": 0,
                        }
                        """));
    }
}
