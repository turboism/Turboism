package dev.turboism.plugin.clipmaskviewer.domain;

import dev.turboism.sdk.cubism.clipmask.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.i18n.PluginLocalization;

/**
 * Pure display helpers turning {@link ClipMaskRecord} values into table cells,
 * node labels, and tooltip fragments. No Swing state lives here.
 */
public final class ClipMaskRecordAdapter {

    private ClipMaskRecordAdapter() {}

    /**
     * First 8 characters of a GUID, or the whole value when shorter; null-safe.
     *
     * @param guid the guid
     * @return the short guid
     */
    public static String shortGuid(final String guid) {
        if (guid == null) {
            return "";
        }
        return guid.length() <= 8 ? guid : guid.substring(0, 8);
    }

    /**
     * Localized display label for a {@link ClipMaskTargetKind}.
     *
     * @param kind the target kind (defaults to {@link ClipMaskTargetKind#ART_MESH} when {@code null})
     * @param localization the localization bundle
     * @return the localized target kind label
     */
    public static String targetKindLabel(final ClipMaskTargetKind kind, final PluginLocalization localization) {
        final ClipMaskTargetKind effective = kind == null ? ClipMaskTargetKind.ART_MESH : kind;
        return switch (effective) {
            case ART_MESH -> localization.text("target.kind.art_mesh");
            case ART_PATH -> localization.text("target.kind.art_path");
            case PART -> localization.text("target.kind.part");
            case ALIAS -> localization.text("target.kind.alias");
        };
    }
}
