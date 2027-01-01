package dev.turboism.adapter.cubism.optimization.atlas;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Provides linear-time bridges for {@code TAE_ModelImageList.updateList()} and
 * {@code doc.model.texture.r.a(CModelSource)}.
 */
public final class TextureAtlasUiListDelegate {

    private static final String TABLE = "texture-atlas-ui-list";

    private static final String LOG_COMPONENT = "texture-atlas-ui";
    private static final String UI_LIST_FALLBACK = "Fast image-list update failed, falling back cleanly to native";
    private static final String ENTRY_MAP_FALLBACK = "Fast atlas entry map build failed, falling back to native";

    private static final String UI_LIST_CLASS =
            "com.live2d.cubism.doc.modeling.ui.atlasEditor.modelImageList.TAE_ModelImageList";
    private static final String MODEL_SOURCE_CLASS = "com.live2d.cubism.doc.model.CModelSource";

    private static final int CASE_ALL = 1;
    private static final int CASE_USED = 2;
    private static final int CASE_UNUSED = 3;
    private static final int CASE_UNUSED_VISIBLE = 4;
    private static final int CASE_USED_SELECTED = 5;

    private static final MethodType UNARY_OBJECT = MethodType.methodType(Object.class, Object.class);
    private static final MethodType UNARY_ITERABLE = MethodType.methodType(Iterable.class, Object.class);
    private static final MethodType UNARY_LIST = MethodType.methodType(List.class, Object.class);
    private static final MethodType UNARY_OBJECT_ARRAY = MethodType.methodType(Object[].class, Object.class);
    private static final MethodType UNARY_VOID = MethodType.methodType(void.class, Object.class);
    private static final MethodType BINARY_VOID = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodType BINARY_BOOLEAN = MethodType.methodType(boolean.class, Object.class, Object.class);
    private static final MethodType LIST_CTOR = MethodType.methodType(Object.class, List.class);

    private static final ReflectCaches.PerClassCache<Optional<UiListHost>> LIST_HOSTS =
            ReflectCaches.perClass(listClass -> {
                return UiListHost.bind(listClass);
            });

    private static final ReflectCaches.PerClassCache<Optional<ConfirmMapHost>> CONFIRM_HOSTS =
            ReflectCaches.perClass(modelSourceClass -> {
                return ConfirmMapHost.bind(modelSourceClass);
            });

    private TextureAtlasUiListDelegate() {}

    static boolean canBind(final Class<?> listClass) {
        return listClass != null && LIST_HOSTS.get(listClass).isPresent();
    }

    /**
     * Updates {@code TAE_ModelImageList}'s filtered items in one linear pass per invocation.
     *
     * @param listWidget host {@code TAE_ModelImageList} instance
     * @return {@code true} when updated, or {@code false} to invoke native logic
     */
    public static boolean tryUpdateList(final Object listWidget) {
        if (listWidget == null) return false;
        final Optional<UiListHost> hostOpt = LIST_HOSTS.get(listWidget.getClass());
        if (hostOpt.isEmpty()) return false;
        final UiListHost host = hostOpt.get();
        try {
            return host.updateList(listWidget);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(LOG_COMPONENT, UI_LIST_FALLBACK, failure);
            return false;
        }
    }

    /**
     * Populates {@code CModelImageGuid -> ModelImageEntry} in one pass across all atlas pages.
     *
     * @param modelSource host {@code CModelSource} instance
     * @param destination host map to populate
     * @return {@code true} on success, or {@code false} to invoke the native nested loops
     */
    // Bytecode-hooked host destination Map has erased key/value types.
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean tryPopulateAtlasEntries(final Object modelSource, final Map destination) {
        if (modelSource == null || destination == null) return false;
        final Optional<ConfirmMapHost> hostOpt = CONFIRM_HOSTS.get(modelSource.getClass());
        if (hostOpt.isEmpty()) return false;
        final ConfirmMapHost host = hostOpt.get();
        try {
            final Object textureManager = host.getTextureManager().invokeExact(modelSource);
            final Iterable<?> atlases = (Iterable<?>) host.getTextureAtlases().invokeExact(textureManager);
            for (final Object atlas : atlases) {
                final Iterable<?> entries =
                        (Iterable<?>) host.getAtlasModelImages().invokeExact(atlas);
                for (final Object entry : entries) {
                    final Object guid = host.getEntryGuid().invokeExact(entry);
                    if (guid == null) {
                        return false;
                    }
                    destination.putIfAbsent(guid, entry);
                }
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(LOG_COMPONENT, ENTRY_MAP_FALLBACK, failure);
            return false;
        }
    }

    private record ConfirmMapHost(
            MethodHandle getTextureManager,
            MethodHandle getTextureAtlases,
            MethodHandle getAtlasModelImages,
            MethodHandle getEntryGuid) {
        static Optional<ConfirmMapHost> bind(final Class<?> modelSourceClass) {
            try {
                if (!MODEL_SOURCE_CLASS.equals(modelSourceClass.getName())) {
                    return Optional.empty();
                }
                final HostTableHandleBinder binder =
                        HostTableHandleBinder.forLoader(TABLE, modelSourceClass.getClassLoader());
                return Optional.of(new ConfirmMapHost(
                        binder.virtual(modelSourceClass, "modelSource.getTextureManager", UNARY_OBJECT),
                        binder.virtual("textureManager.getTextureAtlases", UNARY_ITERABLE),
                        binder.virtual("textureAtlas.getModelImages", UNARY_ITERABLE),
                        binder.virtual("modelImageEntry.getModelImageGuid", UNARY_OBJECT)));
            } catch (HostHandles.HostMemberRefused | LinkageError | SecurityException failure) {
                return Optional.empty();
            }
        }
    }

    private record UiListHost(
            MethodHandle taeDataModelField,
            MethodHandle comboSelectorField,
            MethodHandle allUsingImagesField,
            MethodHandle listModelImageField,
            MethodHandle filterByPartsField,
            int[] switchMap,
            MethodHandle getSelectedItem,
            MethodHandle setModel,
            MethodHandle repaint,
            MethodHandle listModelCtor,
            MethodHandle itemModelImage,
            MethodHandle modelImageGuid,
            MethodHandle isVisibleMethod,
            Class<?> editLayerClass,
            MethodHandle layerModelImage,
            MethodHandle pagesMethod,
            MethodHandle containerLayerMethod,
            MethodHandle containerChildren,
            MethodHandle layerRefGetLayer,
            MethodHandle activePageMethod,
            MethodHandle selectionHolderMethod,
            MethodHandle selectionLayersMethod,
            MethodHandle dataModelSourceMethod,
            MethodHandle modelAllArtMeshes,
            MethodHandle meshTexExt,
            MethodHandle texExtModelImageInput,
            MethodHandle modelImageInputGuid,
            MethodHandle meshParentGuid) {

        static Optional<UiListHost> bind(final Class<?> listClass) {
            try {
                final ClassLoader loader = listClass.getClassLoader();
                if (loader == null || !UI_LIST_CLASS.equals(listClass.getName())) {
                    return Optional.empty();
                }

                final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, loader);
                final MethodHandle dataModelGetter = binder.getter(listClass, "uiList.taeDataModel", UNARY_OBJECT);
                final MethodHandle comboGetter = binder.getter(listClass, "uiList.comboSelector", UNARY_OBJECT);
                final MethodHandle allImagesGetter = binder.getter(listClass, "uiList.allUsingModelImages", UNARY_LIST);
                final MethodHandle listWidgetGetter = binder.getter(listClass, "uiList.listModelImage", UNARY_OBJECT);
                final MethodHandle filterPartsHandle =
                        binder.optionalGetter(listClass, "uiList.filterByParts", UNARY_LIST);

                final int[] switchMap = (int[]) binder.getter("uiListSwitch.map", MethodType.methodType(int[].class))
                        .invokeExact();

                final MethodHandle itemImageHandle = binder.virtual("uiListItem.modelImage", UNARY_OBJECT);
                final Class<?> editLayerClass = binder.loadClass("editLayer");
                final MethodHandle layerModelImageHandle =
                        binder.virtual(editLayerClass, "editLayer.getModelImage", UNARY_OBJECT);

                MethodHandle dataModelSource = null;
                MethodHandle allArtMeshes = null;
                MethodHandle meshTexExt = null;
                MethodHandle texExtInput = null;
                MethodHandle inputGuid = null;
                MethodHandle meshParentGuid = null;
                if (filterPartsHandle != null) {
                    dataModelSource = binder.virtual("dataModel.modelSource", UNARY_OBJECT);
                    allArtMeshes = binder.virtual("modelSource.getAllArtMeshes", UNARY_LIST);
                    meshTexExt = binder.virtual("artMeshSource.getTextureInputExtension", UNARY_OBJECT);
                    texExtInput = binder.virtual("textureInputExt.getModelImageInput", UNARY_OBJECT);
                    inputGuid = binder.virtual("modelImageInput.getModelImageGuid", UNARY_OBJECT);
                    meshParentGuid = binder.virtual("controllableSource.getParentGuid", UNARY_OBJECT);
                }

                return Optional.of(new UiListHost(
                        dataModelGetter,
                        comboGetter,
                        allImagesGetter,
                        listWidgetGetter,
                        filterPartsHandle,
                        switchMap,
                        binder.virtual("comboBox.getSelectedItem", UNARY_OBJECT),
                        binder.virtual("listWidget.setModel", BINARY_VOID),
                        binder.virtual("widget.repaint", UNARY_VOID),
                        binder.construct("listModel.ctor", LIST_CTOR),
                        itemImageHandle,
                        binder.virtual("modelImage.getGuid", UNARY_OBJECT),
                        binder.virtual(listClass, "uiList.isVisible", BINARY_BOOLEAN),
                        editLayerClass,
                        layerModelImageHandle,
                        binder.virtual("dataModel.pages", UNARY_LIST),
                        binder.virtual("atlasPage.containerLayer", UNARY_OBJECT),
                        binder.virtual("containerLayer.getChildren", UNARY_OBJECT_ARRAY),
                        binder.virtual("layerRef.getLayer", UNARY_OBJECT),
                        binder.virtual("dataModel.activePage", UNARY_OBJECT),
                        binder.virtual("atlasPage.selectionHolder", UNARY_OBJECT),
                        binder.virtual("selectionHolder.selectedLayers", UNARY_OBJECT_ARRAY),
                        dataModelSource,
                        allArtMeshes,
                        meshTexExt,
                        texExtInput,
                        inputGuid,
                        meshParentGuid));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return Optional.empty();
            }
        }

        boolean updateList(final Object listWidget) throws Throwable {
            final Object combo = comboSelectorField.invokeExact(listWidget);
            final Object selectedItem = getSelectedItem.invokeExact(combo);
            final int mode = selectedItem == null ? -1 : switchMap[((Enum<?>) selectedItem).ordinal()];
            if (mode < CASE_ALL || mode > CASE_USED_SELECTED) {
                return false;
            }

            final List<?> allItems = (List<?>) allUsingImagesField.invokeExact(listWidget);
            final Object dataModel = taeDataModelField.invokeExact(listWidget);

            final List<?> filteredByMode;
            if (mode == CASE_ALL) {
                filteredByMode = allItems;
            } else {
                final Set<Object> usedImages = collectUsedModelImages(dataModel);
                final Set<Object> selectedGuids = mode == CASE_USED_SELECTED ? collectSelectedGuids(dataModel) : null;
                final List<Object> modeMatches = new ArrayList<>(allItems.size());
                for (int i = 0; i < allItems.size(); i++) {
                    final Object item = allItems.get(i);
                    final Object img = itemModelImage.invokeExact(item);
                    final boolean used = usedImages.contains(img);
                    final boolean match =
                            switch (mode) {
                                case CASE_USED -> used;
                                case CASE_UNUSED -> !used;
                                case CASE_UNUSED_VISIBLE ->
                                    !used && (boolean) isVisibleMethod.invokeExact(listWidget, item);
                                case CASE_USED_SELECTED ->
                                    used && selectedGuids.contains(modelImageGuid.invokeExact(img));
                                default -> false;
                            };
                    if (match) {
                        modeMatches.add(item);
                    }
                }
                filteredByMode = modeMatches;
            }

            final List<?> finalItems;
            if (filterByPartsField == null) {
                finalItems = filteredByMode;
            } else {
                final List<?> filterParts = (List<?>) filterByPartsField.invokeExact(listWidget);
                if (filterParts == null) {
                    finalItems = filteredByMode;
                } else if (filterParts.isEmpty()) {
                    finalItems = List.of();
                } else {
                    final Set<?> filterSet = new HashSet<>(filterParts);
                    final Set<Object> matchedImageGuids = collectMatchingPartImageGuids(dataModel, filterSet);
                    final List<Object> partMatches = new ArrayList<>(filteredByMode.size());
                    for (int i = 0; i < filteredByMode.size(); i++) {
                        final Object item = filteredByMode.get(i);
                        final Object img = itemModelImage.invokeExact(item);
                        final Object guid = modelImageGuid.invokeExact(img);
                        if (matchedImageGuids.contains(guid)) {
                            partMatches.add(item);
                        }
                    }
                    finalItems = partMatches;
                }
            }

            final Object listModel = listModelCtor.invokeExact(finalItems);
            final Object widget = listModelImageField.invokeExact(listWidget);
            setModel.invokeExact(widget, listModel);
            repaint.invokeExact(widget);
            return true;
        }

        private Set<Object> collectUsedModelImages(final Object dataModel) throws Throwable {
            final Set<Object> used = new HashSet<>();
            final List<?> pages = (List<?>) pagesMethod.invokeExact(dataModel);
            for (int i = 0; i < pages.size(); i++) {
                final Object container = containerLayerMethod.invokeExact(pages.get(i));
                final Object[] refs = (Object[]) containerChildren.invokeExact(container);
                if (refs == null) continue;
                for (final Object ref : refs) {
                    final Object layer = layerRefGetLayer.invokeExact(ref);
                    if (editLayerClass.isInstance(layer)) {
                        used.add(layerModelImage.invokeExact(layer));
                    }
                }
            }
            return used;
        }

        private Set<Object> collectSelectedGuids(final Object dataModel) throws Throwable {
            final Set<Object> selected = new HashSet<>();
            final Object page = activePageMethod.invokeExact(dataModel);
            final Object holder = selectionHolderMethod.invokeExact(page);
            final Object[] layers = (Object[]) selectionLayersMethod.invokeExact(holder);
            if (layers == null) return selected;
            for (final Object layer : layers) {
                if (editLayerClass.isInstance(layer)) {
                    final Object modelImage = layerModelImage.invokeExact(layer);
                    if (modelImage != null) {
                        selected.add(modelImageGuid.invokeExact(modelImage));
                    }
                }
            }
            return selected;
        }

        private Set<Object> collectMatchingPartImageGuids(final Object dataModel, final Set<?> filterSet)
                throws Throwable {
            final Set<Object> matched = new HashSet<>();
            final Object modelSource = dataModelSourceMethod.invokeExact(dataModel);
            final List<?> allMeshes = (List<?>) modelAllArtMeshes.invokeExact(modelSource);
            for (int i = 0; i < allMeshes.size(); i++) {
                final Object artMesh = allMeshes.get(i);
                final Object ext = meshTexExt.invokeExact(artMesh);
                if (ext == null) continue;
                final Object input = texExtModelImageInput.invokeExact(ext);
                if (input == null) continue;
                final Object imageGuid = modelImageInputGuid.invokeExact(input);
                if (imageGuid == null) continue;
                if (filterSet.contains(meshParentGuid.invokeExact(artMesh))) {
                    matched.add(imageGuid);
                }
            }
            return matched;
        }
    }
}
