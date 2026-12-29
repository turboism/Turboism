package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for the owned-Moc workflow (plugin-owned Core
 * models built from {@code .moc3} bytes).
 *
 * <p>Evidence (exact public class-file observation, Cubism 5.2.03 and 5.3.02):</p>
 * <ul>
 *   <li>{@code com.live2d.sdk.cubism.core.CubismMoc.instantiate(byte[])} exists in both
 *       5.2.03 and 5.3.02 as a public static method
 *       ({@code ([B)Lcom/live2d/sdk/cubism/core/CubismMoc;}).</li>
 *   <li>{@code CubismMoc.instantiateModel()} ({@code ()Lcom/live2d/sdk/cubism/core/CubismModel;})
 *       exists in both versions.</li>
 *   <li>{@code CubismMoc.getNativeHandle()} ({@code ()J}) and {@code CubismMoc.close()}
 *       ({@code ()V}) exist in both versions.</li>
 *   <li>{@code CubismModel.getNativeHandle()} ({@code ()J}), {@code CubismModel.update()}
 *       ({@code ()V}), and {@code CubismModel.close()} ({@code ()V}) exist in both
 *       versions.</li>
 *   <li>{@code CubismMoc.getMocVersion()} exists in 5.3.02 only; the owned-Moc loader
 *       uses the byte-level {@code Live2DCubismCore.getMocVersion(byte[])} instead
 *       (present in both versions), so this contract needs no version-specific alias
 *       and the 5.2 profile never fails closed on version reads.</li>
 * </ul>
 *
 * <p>This feature contract is promoted into the generated
 * {@link CorePublicApiSelectorContract} roster under the {@code OWNED_MOC} role so the
 * verified Core record carries the lifecycle evidence into provider admission. The role
 * keeps the aliases out of the structural-read call-site table: they are bound and invoked
 * through {@link CorePublicApiProvider} owned-Moc operations instead, and feature admission
 * is still checked with {@link VerifiedMemberResolver#authorizesFeature}.</p>
 */
public final class OwnedMocSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-core-model-read.json:adapterSliceId}";

    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.core.owned-moc.read";

    /** Verification contract constant {@code MOC_CLASS}. */
    public static final String MOC_CLASS = "cubism.core.moc.class";

    /** Verification contract constant {@code MOC_INSTANTIATE}. */
    public static final String MOC_INSTANTIATE = "cubism.core.moc.instantiate";

    /** Verification contract constant {@code MOC_INSTANTIATE_MODEL}. */
    public static final String MOC_INSTANTIATE_MODEL = "cubism.core.moc.instantiate-model";

    /** Verification contract constant {@code MOC_GET_NATIVE_HANDLE}. */
    public static final String MOC_GET_NATIVE_HANDLE = "cubism.core.moc.get-native-handle";

    /** Verification contract constant {@code MOC_CLOSE}. */
    public static final String MOC_CLOSE = "cubism.core.moc.close";

    /** Verification contract constant {@code MODEL_GET_NATIVE_HANDLE}. */
    public static final String MODEL_GET_NATIVE_HANDLE = "cubism.core.model.get-native-handle";

    /** Verification contract constant {@code MODEL_UPDATE}. */
    public static final String MODEL_UPDATE = "cubism.core.model.update";

    /** Verification contract constant {@code MODEL_CLOSE}. */
    public static final String MODEL_CLOSE = "cubism.core.model.close";

    /** Aliases required for both reviewed artifact profiles. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            MOC_CLASS,
            MOC_INSTANTIATE,
            MOC_INSTANTIATE_MODEL,
            MOC_GET_NATIVE_HANDLE,
            MOC_CLOSE,
            MODEL_GET_NATIVE_HANDLE,
            MODEL_UPDATE,
            MODEL_CLOSE);

    private OwnedMocSelectorContract() {}
}
