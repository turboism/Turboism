package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.command.EditorParameterDetailedSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

final class ParameterMetadataTest {

    @Test
    void metadataFactoriesPreserveValuesAndEmptyDescription() {
        final ParameterMetadata empty = ParameterMetadata.empty();
        assertTrue(empty.decimalPlaces().isEmpty());
        assertTrue(empty.description().isEmpty());

        final ParameterMetadata precisionOnly = ParameterMetadata.ofDecimalPlaces(4);
        assertEquals(OptionalInt.of(4), precisionOnly.decimalPlaces());
        assertTrue(precisionOnly.description().isEmpty());

        final ParameterMetadata emptyDesc = ParameterMetadata.ofDescription("");
        assertTrue(emptyDesc.decimalPlaces().isEmpty());
        assertEquals(Optional.of(""), emptyDesc.description());

        final ParameterMetadata both = ParameterMetadata.of(6, "Fine eye open");
        assertEquals(OptionalInt.of(6), both.decimalPlaces());
        assertEquals(Optional.of("Fine eye open"), both.description());
    }

    @Test
    void metadataValidatesDecimalPlacesBoundsAndNullDescription() {
        assertEquals(0, ParameterMetadata.ofDecimalPlaces(0).decimalPlaces().getAsInt());
        assertEquals(6, ParameterMetadata.ofDecimalPlaces(6).decimalPlaces().getAsInt());

        assertThrows(IllegalArgumentException.class, () -> ParameterMetadata.ofDecimalPlaces(-1));
        assertThrows(IllegalArgumentException.class, () -> ParameterMetadata.ofDecimalPlaces(7));
        assertThrows(NullPointerException.class, () -> ParameterMetadata.ofDescription(null));
        assertThrows(NullPointerException.class, () -> ParameterMetadata.of(2, null));
        assertThrows(NullPointerException.class, () -> new ParameterMetadata(null, Optional.empty()));
        assertThrows(NullPointerException.class, () -> new ParameterMetadata(OptionalInt.empty(), null));
    }

    @Test
    void validateDecimalPlacesForRangeEnforcesStrictSnapEpsilonLessThanSpan() {
        // 0 decimal places -> snapEpsilon = 1.0f; span = 60.0f -> valid
        ParameterMetadata.validateDecimalPlacesForRange(0, -30.0f, 30.0f);
        // 1 decimal place -> snapEpsilon = 0.1f; span = 1.0f -> valid
        ParameterMetadata.validateDecimalPlacesForRange(1, 0.0f, 1.0f);
        // 6 decimal places -> snapEpsilon = 1e-6f; span = 0.01f -> valid
        ParameterMetadata.validateDecimalPlacesForRange(6, 0.0f, 0.01f);

        // 0 decimal places -> snapEpsilon = 1.0f; span = 1.0f -> 1.0 < 1.0 is false -> rejected
        assertThrows(
                IllegalArgumentException.class, () -> ParameterMetadata.validateDecimalPlacesForRange(0, 0.0f, 1.0f));
        // 1 decimal place -> snapEpsilon = 0.1f; span = 0.1f -> rejected
        assertThrows(
                IllegalArgumentException.class, () -> ParameterMetadata.validateDecimalPlacesForRange(1, 0.0f, 0.1f));
        // Non-finite or inverted range -> rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> ParameterMetadata.validateDecimalPlacesForRange(2, Float.NaN, 1.0f));
        assertThrows(
                IllegalArgumentException.class, () -> ParameterMetadata.validateDecimalPlacesForRange(2, 1.0f, 1.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> ParameterMetadata.validateDecimalPlacesForRange(-1, -30.0f, 30.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> ParameterMetadata.validateDecimalPlacesForRange(7, -30.0f, 30.0f));
    }

    @Test
    void detailedSettingRequestValidatesAllFieldsAndTargetsOpenParameterSetting() {
        final EditorParameterDetailedSettingRequest request = new EditorParameterDetailedSettingRequest(
                "ParamAngleX", "Angle X", -30.0f, 0.0f, 30.0f, false, 3, "Head yaw");
        assertEquals(EditorParameterizedCommand.OPEN_PARAMETER_SETTING, request.command());
        assertEquals(3, request.decimalPlaces());
        assertEquals("Head yaw", request.description());

        final EditorParameterDetailedSettingRequest emptyDesc = new EditorParameterDetailedSettingRequest(
                "ParamEyeLOpen", "Eye L Open", 0.0f, 1.0f, 1.0f, false, 2, "");
        assertEquals("", emptyDesc.description());
        assertFalse(emptyDesc.repeat());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorParameterDetailedSettingRequest(
                        "ParamEyeLOpen", "Eye L Open", 0.0f, 1.0f, 1.0f, false, 0, ""));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorParameterDetailedSettingRequest(
                        "ParamAngleX", "Angle X", -30.0f, 0.0f, 30.0f, false, 7, ""));
        assertThrows(
                NullPointerException.class,
                () -> new EditorParameterDetailedSettingRequest(
                        "ParamAngleX", "Angle X", -30.0f, 0.0f, 30.0f, false, 2, null));
    }
}
