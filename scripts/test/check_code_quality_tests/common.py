#!/usr/bin/env python3
"""Self-test for check_code_quality.py: every rule must fail closed on a seeded violation."""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

CHECKER = Path(__file__).resolve().parents[1] / "check_code_quality.py"

DOCUMENTED_TYPE = """package dev.turboism.sample;

/** Documented sample. */
public final class Sample {

    /** Documented method. */
    public int value() {
        return 1;
    }

    @Override
    public String toString() {
        return "sample";
    }
}
"""

UNDOCUMENTED_TYPE = """package dev.turboism.sample;

public final class Undocumented {

    /** Documented method. */
    public int value() {
        return 1;
    }
}
"""

UNDOCUMENTED_METHOD = """package dev.turboism.sample;

/** Documented sample. */
public final class Partial {

    public int value() {
        return 1;
    }
}
"""

# Interface members are public without the keyword: implicit, default and static
# methods are all public API, while a private helper is not. Only the class-level
# Javadoc exists, so implicit(), defaulted() and utility() must be reported.
INTERFACE_GAPS = """package dev.turboism.sample;

/** Documented contract. */
public interface Contract {

    void implicit();

    default int defaulted() {
        return 1;
    }

    static void utility() {
    }

    private void hidden() {
    }
}
"""

DOCUMENTED_INTERFACE = """package dev.turboism.sample;

/** Documented contract. */
public interface Contract {

    /** Documented method. */
    void implicit();

    /** Documented method. */
    default int defaulted() {
        return 1;
    }

    private void hidden() {
    }

    /** Documented nested type. */
    class Nested {
    }
}
"""

# An ordinary block comment is not a doc comment; neither the type nor the
# method may count it as Javadoc.
BLOCK_COMMENTS = """package dev.turboism.sample;

/* An ordinary block comment is not Javadoc. */
public final class Blocked {

    /* Also not Javadoc. */
    public int value() {
        return 1;
    }
}
"""

# Comment-shaped text inside a string literal is not documentation.
STRING_LITERAL = """package dev.turboism.sample;

/** Documented. */
public final class Stringy {

    static final String FAKE = "/** not documentation */";

    public int value() {
        return 1;
    }
}
"""

# Javadoc belongs to the declaration it precedes; first()'s comment does not
# cover second().
PRIOR_MEMBER_DOC = """package dev.turboism.sample;

/** Documented. */
public final class Prior {

    /** Only documents first(). */
    public int first() {
        return 1;
    }

    public int second() {
        return 2;
    }
}
"""

# A public nested type inside a public top-level type is public API: both the
# undocumented nested type and its undocumented public method must be reported.
NESTED_GAPS = """package dev.turboism.sample;

/** Documented outer. */
public final class Outer {

    public static final class Inner {

        public int value() {
            return 1;
        }
    }
}
"""

# Nested types inside an interface are implicitly public static.
INTERFACE_NESTED_GAP = """package dev.turboism.sample;

/** Documented contract. */
public interface Contract {

    class Nested {

        public int value() {
            return 1;
        }
    }
}
"""

# Package-private declarations are not public API; their members are not
# publicly reachable either, even when declared public.
PACKAGE_PRIVATE = """package dev.turboism.sample;

final class Internal {

    public int value() {
        return 1;
    }

    public static class Nested {

        public int inner() {
            return 2;
        }
    }
}
"""

# The @Override exemption also applies to the java.lang.Override spelling.
QUALIFIED_OVERRIDE = """package dev.turboism.sample;

/** Documented. */
public final class Qualified {

    @java.lang.Override
    public String toString() {
        return "q";
    }
}
"""

# Generic signatures and annotations may span multiple lines; a real Javadoc
# comment still documents the declaration.
MULTILINE_DOCUMENTED = """package dev.turboism.sample;

import java.util.List;
import java.util.Map;

/** Documented. */
public final class Generics {

    /** Documented. */
    public <
            T extends Comparable<T>,
            R extends List<T>>
        Map<T, R> convert(
            T input,
            R other) {
        return null;
    }

    /** Documented. */
    @SuppressWarnings(
        "unchecked")
    @Deprecated
    public int value() {
        return 0;
    }
}
"""

# An undocumented public method whose signature spans lines must still be found.
MULTILINE_UNDOCUMENTED = """package dev.turboism.sample;

/** Documented. */
public final class Generics {

    public <
            T extends Comparable<T>>
        T pick(
            T input) {
        return input;
    }
}
"""

# Annotation-type elements are implicitly public interface methods.
ANNOTATION_ELEMENT_GAP = """package dev.turboism.sample;

/** Documented annotation. */
public @interface Marker {

    String value();
}
"""

# Enum, record and sealed declarations follow the same rule: the type and its
# public methods need Javadoc; fields and constructors are not new targets.
JAVA17_SHAPES = """package dev.turboism.sample;

/** Documented. */
public enum Level {
    /** Documented. */
    HIGH,
    /** Documented. */
    LOW;

    /** Documented. */
    public int rank() {
        return 0;
    }
}
"""

RECORD_GAP = """package dev.turboism.sample;

/** Documented. */
public record Point(int x, int y) {

    public int sum() {
        return x + y;
    }
}
"""

SEALED_TREE = """package dev.turboism.sample;

/** Documented. */
public sealed interface Shape permits Circle {

    /** Documented. */
    void draw();
}

final class Circle implements Shape {

    @Override
    public void draw() {
    }
}
"""

BROKEN_SOURCE = """package dev.turboism.sample;

public final class Broken {
    public int value( {
}
"""


def run(
    root: Path,
    rules: str,
    extra: list[str] | None = None,
    env: dict[str, str] | None = None,
) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, str(CHECKER), str(root), "--rules", rules] + (extra or []),
        capture_output=True,
        text=True,
        env=env,
    )


def write(root: Path, relative: str, text: str) -> None:
    path = root / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
