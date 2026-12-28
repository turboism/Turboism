package dev.turboism.adapter.cubism.editor.history.decoder.basicdata;

import java.util.Set;

/**
 * Declarative descriptor binding one host undo field and live getter to a semantic property and codec name.
 */
public record BasicDataFieldSpec(
        String property,
        String hostFieldName,
        String undoAlias,
        String liveAlias,
        String codecName,
        Set<String> extraAliases,
        String liveInstanceGuardAlias) {}
