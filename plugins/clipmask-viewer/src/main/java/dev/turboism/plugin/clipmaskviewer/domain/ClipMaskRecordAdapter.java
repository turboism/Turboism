package dev.turboism.plugin.clipmaskviewer.domain;

import dev.turboism.sdk.cubism.clipmask.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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

    /**
     * Filters a record pool by {@code allowedTargetKinds}, keeping any record whose target kind is
     * allowed plus any mask node referenced by an allowed masked target so directed mask edges
     * remain intact.
     *
     * @param pool the candidate records
     * @param allowedTargetKinds the enabled target kinds
     * @return the filtered records
     */
    public static List<ClipMaskRecord> filterByTargetKinds(
            final List<ClipMaskRecord> pool, final Set<ClipMaskTargetKind> allowedTargetKinds) {
        if (allowedTargetKinds.size() == ClipMaskTargetKind.values().length) {
            return pool;
        }
        if (allowedTargetKinds.isEmpty()) {
            return List.of();
        }
        final Set<String> requiredMaskGuids = new HashSet<>();
        for (ClipMaskRecord record : pool) {
            if (record != null && allowedTargetKinds.contains(record.targetKind())) {
                requiredMaskGuids.addAll(record.orderedMaskGuids());
            }
        }
        final List<ClipMaskRecord> filtered = new ArrayList<>();
        for (ClipMaskRecord record : pool) {
            if (record != null
                    && (allowedTargetKinds.contains(record.targetKind())
                            || requiredMaskGuids.contains(record.guid()))) {
                filtered.add(record);
            }
        }
        return filtered;
    }
}
