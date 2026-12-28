package dev.turboism.adapter.cubism.optimization.atlas;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BytecodeContractTable;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.WrongMethodTypeException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Provides linear-time bridges for {@code TAE_ModelImageList.updateList()} and
 * {@code doc.model.texture.r.a(CModelSource)}.
 */
public final class TextureAtlasUiListDelegate {

    private static final String CONTRACT_ID = "atlas-ui-list";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String LOG_COMPONENT = "texture-atlas-ui";
    private static final String UI_LIST_FALLBACK = "Fast image-list update failed, falling back cleanly to native";
    private static final String ENTRY_MAP_FALLBACK = "Fast atlas entry map build failed, falling back to native";

    private static final String UI_LIST_CLASS =
            "com.live2d.cubism.doc.modeling.ui.atlasEditor.modelImageList.TAE_ModelImageList";
    private static final String EDIT_LAYER_CLASS =
            "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE__EditLayer_ModelImage";
    private static final String MODEL_SOURCE_CLASS = "com.live2d.cubism.doc.model.CModelSource";
    private static final String CONTAINER_LAYER_INTERNAL = OptimizationAtlasHostNames.CONTAINER_LAYER_INTERNAL;
    private static final String DATA_MODEL_INTERNAL =
            "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/TAE_DataModel";
    private static final String LAYER_SEL_HOLDER_INTERNAL = OptimizationAtlasHostNames.LAYER_SEL_HOLDER_INTERNAL;
    private static final String LAYER_REF_CLASS = OptimizationAtlasHostNames.LAYER_REF_CLASS;
    private static final String LIST_MODEL_CLASS = OptimizationAtlasHostNames.LIST_MODEL_CLASS;
    private static final String FIELD_DATA_MODEL = "taeDataModel";
    private static final String FIELD_COMBO = "comboSelector";
    private static final String FIELD_ALL_IMAGES = "allUsingModelImages";
    private static final String FIELD_LIST_WIDGET = "listModelImage";
    private static final String FIELD_FILTER_PARTS = "filterByParts";
    private static final String FIELD_SWITCH_MAP = OptimizationAtlasHostNames.FIELD_SWITCH_MAP;
    private static final String METHOD_IS_USED = "isUsed";
    private static final String METHOD_IS_VISIBLE = "isVisible";
    private static final String METHOD_IS_SELECTED = "isSelected";
    private static final String METHOD_UPDATE_LIST = "updateList";
    private static final String METHOD_GET_SELECTED_ITEM = "getSelectedItem";
    private static final String METHOD_SET_MODEL = "setModel";
    private static final String METHOD_REPAINT = "repaint";
    private static final String METHOD_ITEM_IMAGE = OptimizationAtlasHostNames.METHOD_ITEM_IMAGE;
    private static final String METHOD_MODEL_IMAGE_GUID = hostSymbol("controllableSource.getGuid");
    private static final String METHOD_LAYER_MODEL_IMAGE = hostSymbol("modelImageEntry.getModelImage");
    private static final String METHOD_CHILDREN = hostSymbol("gEntity.getChildren");
    private static final String METHOD_REF_LAYER = hostSymbol("cLayerInputData.getLayer");
    private static final String METHOD_SELECTED_LAYERS = OptimizationAtlasHostNames.METHOD_SELECTED_LAYERS;
    private static final String METHOD_GET_TEXTURE_MANAGER = hostSymbol("modelSource.getTextureManager");
    private static final String METHOD_GET_ATLASES = hostSymbol("textureManager.getTextureAtlases");
    private static final String METHOD_GET_ATLAS_IMAGES = hostSymbol("textureAtlas.getModelImages");
    private static final String METHOD_ENTRY_GUID = hostSymbol("modelImageEntry.getModelImageGuid");
    private static final String METHOD_ALL_ART_MESHES = hostSymbol("cModel.getAllArtMeshes");
    private static final String METHOD_TEX_INPUT_EXT = hostSymbol("cArtMeshSource.getTextureInputExtension");
    private static final String METHOD_MODEL_IMAGE_INPUT = hostSymbol("cArtPathBrush.getModelImageInput");
    private static final String METHOD_PARENT_GUID = hostSymbol("aCResourceEntry.getParentGuid");
    private static final String CLASS_SUFFIX = ".class";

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

    private static MethodHandle unreflectMethod(final Method method, final MethodType shape)
            throws IllegalAccessException {
        try {
            return MethodHandles.publicLookup().unreflect(method).asType(shape);
        } catch (IllegalAccessException nonPublicOwner) {
            if (!method.trySetAccessible()) {
                throw nonPublicOwner;
            }
            return MethodHandles.lookup().unreflect(method).asType(shape);
        }
    }

    private static MethodHandle unreflectGetter(final Field field, final MethodType shape)
            throws IllegalAccessException {
        try {
            return MethodHandles.publicLookup().unreflectGetter(field).asType(shape);
        } catch (IllegalAccessException nonPublicOwner) {
            if (!field.trySetAccessible()) {
                throw nonPublicOwner;
            }
            return MethodHandles.lookup().unreflectGetter(field).asType(shape);
        }
    }

    private static MethodHandle unreflectConstructor(final Constructor<?> ctor, final MethodType shape)
            throws IllegalAccessException {
        try {
            return MethodHandles.publicLookup().unreflectConstructor(ctor).asType(shape);
        } catch (IllegalAccessException nonPublicOwner) {
            if (!ctor.trySetAccessible()) {
                throw nonPublicOwner;
            }
            return MethodHandles.lookup().unreflectConstructor(ctor).asType(shape);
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
                final Method getTexMgr = HostHandleBinder.publicMethod(modelSourceClass, METHOD_GET_TEXTURE_MANAGER);
                final Class<?> texMgrClass = getTexMgr.getReturnType();
                final Method getAtlases = HostHandleBinder.publicMethod(texMgrClass, METHOD_GET_ATLASES);
                final ClassLoader loader = modelSourceClass.getClassLoader();
                final Class<?> atlasClass =
                        loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas");
                final Class<?> entryClass = loader.loadClass(
                        "com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry");
                return Optional.of(new ConfirmMapHost(
                        unreflectMethod(getTexMgr, UNARY_OBJECT),
                        unreflectMethod(getAtlases, UNARY_ITERABLE),
                        unreflectMethod(
                                HostHandleBinder.publicMethod(atlasClass, METHOD_GET_ATLAS_IMAGES), UNARY_ITERABLE),
                        unreflectMethod(HostHandleBinder.publicMethod(entryClass, METHOD_ENTRY_GUID), UNARY_OBJECT)));
            } catch (ReflectiveOperationException
                    | LinkageError
                    | SecurityException
                    | WrongMethodTypeException failure) {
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
                final ListBytecodeInfo info = inspectUiListBytecode(listClass);
                if (info == null) return Optional.empty();

                final Field dataModelField = accessibleField(listClass, FIELD_DATA_MODEL);
                final Field comboField = accessibleField(listClass, FIELD_COMBO);
                final Field allImagesField = accessibleField(listClass, FIELD_ALL_IMAGES);
                final Field listWidgetField = accessibleField(listClass, FIELD_LIST_WIDGET);
                final Field filterPartsField = optionalField(listClass, FIELD_FILTER_PARTS);

                final Class<?> switchClass = loader.loadClass(UI_LIST_CLASS + OptimizationAtlasHostNames.SWITCH_CLASS);
                final Field switchField = HostHandleBinder.declaredField(switchClass, FIELD_SWITCH_MAP);
                switchField.setAccessible(true);
                final int[] switchMap = (int[]) switchField.get(null);

                final Class<?> itemClass = loader.loadClass(UI_LIST_CLASS + OptimizationAtlasHostNames.ITEM_CLASS);
                final Method itemImage = HostHandleBinder.publicMethod(itemClass, METHOD_ITEM_IMAGE);
                final Class<?> modelImageClass = itemImage.getReturnType();
                final Method imageGuid = HostHandleBinder.publicMethod(modelImageClass, METHOD_MODEL_IMAGE_GUID);

                final Class<?> listModelClass = loader.loadClass(LIST_MODEL_CLASS);
                final Constructor<?> listModelCtor = HostHandleBinder.publicConstructor(listModelClass, List.class);

                final Class<?> editLayerClass = loader.loadClass(EDIT_LAYER_CLASS);
                final Method layerModelImage = HostHandleBinder.publicMethod(editLayerClass, METHOD_LAYER_MODEL_IMAGE);

                final Class<?> dataModelClass = dataModelField.getType();
                final Method pagesMethod = HostHandleBinder.publicMethod(dataModelClass, info.pagesMethodName);
                final Class<?> pageClass = loader.loadClass(info.pageInternalName.replace('/', '.'));
                final Method containerLayerMethod =
                        HostHandleBinder.publicMethod(pageClass, info.containerLayerMethodName);
                final Method childrenMethod =
                        HostHandleBinder.publicMethod(containerLayerMethod.getReturnType(), METHOD_CHILDREN);
                final Class<?> refClass = loader.loadClass(LAYER_REF_CLASS);
                final Method refLayerMethod = HostHandleBinder.publicMethod(refClass, METHOD_REF_LAYER);

                final Method activePageMethod =
                        HostHandleBinder.publicMethod(dataModelClass, info.activePageMethodName);
                final Method selectionHolderMethod =
                        HostHandleBinder.publicMethod(pageClass, info.selectionHolderMethodName);
                final Method selectionLayersMethod =
                        HostHandleBinder.publicMethod(selectionHolderMethod.getReturnType(), METHOD_SELECTED_LAYERS);

                MethodHandle filterByPartsHandle = null;
                MethodHandle dataModelSource = null;
                MethodHandle allArtMeshes = null;
                MethodHandle meshTexExt = null;
                MethodHandle texExtInput = null;
                MethodHandle inputGuid = null;
                MethodHandle meshParentGuid = null;
                if (filterPartsField != null) {
                    if (info.modelSourceMethodName == null) {
                        return Optional.empty();
                    }
                    filterByPartsHandle = unreflectGetter(filterPartsField, UNARY_LIST);
                    final Method dataModelSourceMethod =
                            HostHandleBinder.publicMethod(dataModelClass, info.modelSourceMethodName);
                    final Class<?> srcClass = dataModelSourceMethod.getReturnType();
                    final Method allArtMeshesMethod = HostHandleBinder.publicMethod(srcClass, METHOD_ALL_ART_MESHES);
                    final Class<?> artMeshClass =
                            loader.loadClass("com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource");
                    final Method meshTexExtMethod = HostHandleBinder.publicMethod(artMeshClass, METHOD_TEX_INPUT_EXT);
                    final Class<?> extClass = meshTexExtMethod.getReturnType();
                    final Method texExtInputMethod = HostHandleBinder.publicMethod(extClass, METHOD_MODEL_IMAGE_INPUT);
                    final Class<?> inputClass = texExtInputMethod.getReturnType();
                    final Method inputGuidMethod = HostHandleBinder.publicMethod(inputClass, METHOD_ENTRY_GUID);
                    final Method meshParentGuidMethod = HostHandleBinder.publicMethod(artMeshClass, METHOD_PARENT_GUID);

                    dataModelSource = unreflectMethod(dataModelSourceMethod, UNARY_OBJECT);
                    allArtMeshes = unreflectMethod(allArtMeshesMethod, UNARY_LIST);
                    meshTexExt = unreflectMethod(meshTexExtMethod, UNARY_OBJECT);
                    texExtInput = unreflectMethod(texExtInputMethod, UNARY_OBJECT);
                    inputGuid = unreflectMethod(inputGuidMethod, UNARY_OBJECT);
                    meshParentGuid = unreflectMethod(meshParentGuidMethod, UNARY_OBJECT);
                }

                return Optional.of(new UiListHost(
                        unreflectGetter(dataModelField, UNARY_OBJECT),
                        unreflectGetter(comboField, UNARY_OBJECT),
                        unreflectGetter(allImagesField, UNARY_LIST),
                        unreflectGetter(listWidgetField, UNARY_OBJECT),
                        filterByPartsHandle,
                        switchMap,
                        unreflectMethod(
                                HostHandleBinder.publicMethod(comboField.getType(), METHOD_GET_SELECTED_ITEM),
                                UNARY_OBJECT),
                        unreflectMethod(
                                HostHandleBinder.publicMethod(
                                        listWidgetField.getType(), METHOD_SET_MODEL, listModelClass),
                                BINARY_VOID),
                        unreflectMethod(
                                HostHandleBinder.publicMethod(listWidgetField.getType(), METHOD_REPAINT), UNARY_VOID),
                        unreflectConstructor(listModelCtor, LIST_CTOR),
                        unreflectMethod(itemImage, UNARY_OBJECT),
                        unreflectMethod(imageGuid, UNARY_OBJECT),
                        unreflectMethod(
                                HostHandleBinder.publicMethod(listClass, METHOD_IS_VISIBLE, itemClass), BINARY_BOOLEAN),
                        editLayerClass,
                        unreflectMethod(layerModelImage, UNARY_OBJECT),
                        unreflectMethod(pagesMethod, UNARY_LIST),
                        unreflectMethod(containerLayerMethod, UNARY_OBJECT),
                        unreflectMethod(childrenMethod, UNARY_OBJECT_ARRAY),
                        unreflectMethod(refLayerMethod, UNARY_OBJECT),
                        unreflectMethod(activePageMethod, UNARY_OBJECT),
                        unreflectMethod(selectionHolderMethod, UNARY_OBJECT),
                        unreflectMethod(selectionLayersMethod, UNARY_OBJECT_ARRAY),
                        dataModelSource,
                        allArtMeshes,
                        meshTexExt,
                        texExtInput,
                        inputGuid,
                        meshParentGuid));
            } catch (ReflectiveOperationException
                    | IOException
                    | LinkageError
                    | SecurityException
                    | WrongMethodTypeException failure) {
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

        private static Field accessibleField(final Class<?> owner, final String name) throws NoSuchFieldException {
            final Field field = HostHandleBinder.declaredField(owner, name);
            field.setAccessible(true);
            return field;
        }

        private static Field optionalField(final Class<?> owner, final String name) {
            try {
                return accessibleField(owner, name);
            } catch (NoSuchFieldException absent) {
                return null;
            }
        }
    }

    private static final class ListBytecodeInfo {
        String helperInternalName;
        String helperUsedMethod;
        String pagesMethodName;
        String pageInternalName;
        String containerLayerMethodName;
        String activePageMethodName;
        String selectionHolderMethodName;
        String modelSourceMethodName;
    }

    private static ListBytecodeInfo inspectUiListBytecode(final Class<?> listClass) throws IOException {
        final ClassLoader loader = listClass.getClassLoader();
        final byte[] listBytes = readResource(loader, UI_LIST_CLASS.replace('.', '/') + CLASS_SUFFIX);
        if (listBytes == null) return null;
        final ListBytecodeInfo info = new ListBytecodeInfo();

        AdapterBytecode.newClassReader(listBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                if (METHOD_IS_USED.equals(name)) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitMethodInsn(
                                                final int op,
                                                final String owner,
                                                final String m,
                                                final String d,
                                                final boolean itf) {
                                            if (op == Opcodes.INVOKEVIRTUAL
                                                    && d.startsWith("(L" + DATA_MODEL_INTERNAL)) {
                                                info.helperInternalName = owner;
                                                info.helperUsedMethod = m;
                                            }
                                        }
                                    };
                                }
                                if (METHOD_IS_SELECTED.equals(name)) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitMethodInsn(
                                                final int op,
                                                final String owner,
                                                final String m,
                                                final String d,
                                                final boolean itf) {
                                            if (op == Opcodes.INVOKEVIRTUAL
                                                    && DATA_MODEL_INTERNAL.equals(owner)
                                                    && d.startsWith("()L")) {
                                                info.activePageMethodName = m;
                                            } else if (op == Opcodes.INVOKEVIRTUAL
                                                    && info.pageInternalName == null
                                                    && d.equals("()L" + LAYER_SEL_HOLDER_INTERNAL + ";")) {
                                                info.pageInternalName = owner;
                                                info.selectionHolderMethodName = m;
                                            }
                                        }
                                    };
                                }
                                if (METHOD_UPDATE_LIST.equals(name)) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitMethodInsn(
                                                final int op,
                                                final String owner,
                                                final String m,
                                                final String d,
                                                final boolean itf) {
                                            if (op == Opcodes.INVOKEVIRTUAL
                                                    && DATA_MODEL_INTERNAL.equals(owner)
                                                    && d.equals("()L" + MODEL_SOURCE_CLASS.replace('.', '/') + ";")) {
                                                info.modelSourceMethodName = m;
                                            }
                                        }
                                    };
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

        if (info.helperInternalName == null
                || info.activePageMethodName == null
                || info.selectionHolderMethodName == null) {
            return null;
        }
        final byte[] helperBytes = readResource(loader, info.helperInternalName + CLASS_SUFFIX);
        if (helperBytes == null) return null;
        AdapterBytecode.newClassReader(helperBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                if (!info.helperUsedMethod.equals(name)
                                        || !desc.startsWith("(L" + DATA_MODEL_INTERNAL)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int op,
                                            final String owner,
                                            final String m,
                                            final String d,
                                            final boolean itf) {
                                        if (op == Opcodes.INVOKEVIRTUAL
                                                && DATA_MODEL_INTERNAL.equals(owner)
                                                && "()Ljava/util/ArrayList;".equals(d)) {
                                            info.pagesMethodName = m;
                                        } else if (op == Opcodes.INVOKEVIRTUAL
                                                && info.pageInternalName.equals(owner)
                                                && ("()L" + CONTAINER_LAYER_INTERNAL + ";").equals(d)) {
                                            info.containerLayerMethodName = m;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (info.pagesMethodName == null || info.containerLayerMethodName == null) {
            return null;
        }
        return info;
    }

    private static byte[] readResource(final ClassLoader loader, final String path) throws IOException {
        try (InputStream stream = loader.getResourceAsStream(path)) {
            return stream == null ? null : stream.readAllBytes();
        }
    }
}
