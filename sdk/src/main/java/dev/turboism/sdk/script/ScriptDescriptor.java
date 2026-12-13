package dev.turboism.sdk.script;

import java.util.List;
import java.util.Objects;

/** Immutable public metadata for one installed script. */
public record ScriptDescriptor(
        ScriptId id, String name, String version, ScriptLanguage language, String entry, List<String> permissions) {

    public ScriptDescriptor {
        id = Objects.requireNonNull(id, "id");
        name = ScriptContracts.requireTrimmedText(name, "name", ScriptContracts.MAX_NAME_LENGTH);
        version = ScriptContracts.requireTrimmedText(version, "version", ScriptContracts.MAX_IDENTIFIER_LENGTH);
        language = Objects.requireNonNull(language, "language");
        entry = ScriptContracts.requireTrimmedText(entry, "entry", ScriptContracts.MAX_ENTRY_LENGTH);
        permissions = List.copyOf(Objects.requireNonNull(permissions, "permissions"));
    }
}
