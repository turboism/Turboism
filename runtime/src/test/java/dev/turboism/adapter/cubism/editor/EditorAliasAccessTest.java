package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAliasSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.ui.host.HostReadEpoch;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class EditorAliasAccessTest {

    @Test
    void maskIdsShortCircuitsEmptyClipGuidListWithoutScanningArtMeshes() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(), "session-a");
        final CubismModel model = access.active();

        fixture.resetCounters();
        final Alias unmasked = model.aliases().find(new AliasId("AliasEmpty"));
        assertEquals(List.of(), unmasked.maskIds());
        assertEquals(0, fixture.source.allArtMeshesCalls);

        fixture.resetCounters();
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            for (final Alias alias : model.aliases().all()) {
                if (alias.id().equals(new AliasId("AliasEmpty"))) {
                    assertEquals(List.of(), alias.maskIds());
                }
            }
        }
        assertEquals(0, fixture.source.allArtMeshesCalls);
    }

    @Test
    void maskIdsAndBindingsReuseReadScopeCacheAcrossAliasesAndPartsAndInvalidateOnWrite() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(), "session-a");
        final CubismModel model = access.active();

        final Object unknownGuid = new Object() {
            @Override
            public String toString() {
                return "UnknownAliasMaskGuid";
            }
        };
        fixture.aliasMaskedB.clipGuids.add(unknownGuid);

        fixture.resetCounters();
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final List<Alias> aliases = model.aliases().all();
            final List<Part> parts = model.parts().all();
            assertEquals(3, aliases.size());
            assertEquals(1, parts.size());

            // Unmasked alias triggers zero all-art-meshes scans.
            assertEquals(List.of(), aliases.get(0).maskIds());
            assertEquals(0, fixture.source.allArtMeshesCalls);

            // Masked aliases and masked part all share the single ReadSnapshotState GUID map.
            assertEquals(List.of(new ArtMeshId("ArtMeshA")), aliases.get(1).maskIds());
            assertEquals(
                    List.of(new ArtMeshId("ArtMeshB"), new ArtMeshId("UnknownAliasMaskGuid")),
                    aliases.get(2).maskIds());
            assertEquals(List.of(new ArtMeshId("ArtMeshA")), parts.get(0).maskIds());

            assertEquals(1, fixture.source.allArtMeshesCalls);
            assertEquals(1, fixture.source.allAliasesCalls);
            assertEquals(1, fixture.source.partsCalls);
            assertEquals(1, fixture.model.partsCalls);

            // Trigger host write invalidation; subsequent reads refresh and see updated masks.
            fixture.aliasMaskedA.clipGuids.clear();
            fixture.aliasMaskedA.clipGuids.add(fixture.artB.guid);
            HostReadEpoch.noteHostWrite();

            assertEquals(List.of(new ArtMeshId("ArtMeshB")), aliases.get(1).maskIds());
            assertEquals(2, fixture.source.allArtMeshesCalls);
            assertEquals(2, fixture.source.allAliasesCalls);

            // Removing an alias after host write makes its handle stale.
            fixture.source.aliases.remove(fixture.aliasMaskedB);
            HostReadEpoch.noteHostWrite();
            assertThrows(IllegalStateException.class, aliases.get(2)::maskIds);
        }
    }

    private static VerifiedMemberResolver resolver() {
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(Host.class),
                "instance",
                desc(Host.class),
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(method(
                "cubism.editor-model.app-controller.current-document",
                Host.class,
                "currentDocument",
                desc(Document.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)));
        selectors.add(method(
                "cubism.editor-model.modeling-document.model-source",
                Document.class,
                "modelSource",
                desc(ModelSource.class)));
        selectors.add(method(
                "cubism.editor-model.model-source.current-instance", ModelSource.class, "model", desc(Model.class)));
        selectors.add(method("cubism.editor-model.model-source.guid", ModelSource.class, "guid", desc(HostId.class)));
        selectors.add(method("cubism.editor-model.guid.value", HostId.class, "value", "()Ljava/lang/String;"));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.model.class", internal(Model.class)));
        selectors.add(
                method("cubism.editor-model.model-source.parts", ModelSource.class, "parts", "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.model-source.all-aliases", ModelSource.class, "allAliases", "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.model-source.all-art-meshes",
                ModelSource.class,
                "allArtMeshes",
                "()Ljava/util/List;"));
        selectors.add(method("cubism.editor-model.model.parts", Model.class, "parts", "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-model.model.get-object",
                Model.class,
                "getObject",
                "(" + type(HostId.class) + ")" + type(Object.class)));
        selectors.add(StaticSelector.classSelector("cubism.editor-model.part.class", internal(HostPart.class)));
        selectors.add(method("cubism.editor-model.part.source", HostPart.class, "source", desc(PartSource.class)));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartSource.class)));
        selectors.add(method("cubism.editor-model.part-source.id", PartSource.class, "id", desc(HostId.class)));
        selectors.add(method(
                "cubism.editor-model.part-source.clip-guid-list",
                PartSource.class,
                "clipGuidList",
                "()Ljava/util/List;"));
        selectors.add(method("cubism.editor-model.part-id.value", HostId.class, "value", "()Ljava/lang/String;"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.alias-source.class", internal(AliasSource.class)));
        selectors.add(method(
                "cubism.editor-model.alias-source.clip-guid-list",
                AliasSource.class,
                "clipGuidList",
                "()Ljava/util/List;"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSource.class)));
        selectors.add(method(
                "cubism.editor-model.art-mesh-source.guid", ArtMeshSource.class, "guid", "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-model.parameter-controllable-source.id", NamedSource.class, "id", desc(HostId.class)));
        selectors.add(method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"));

        final Set<String> existingAliases =
                selectors.stream().map(StaticSelector::alias).collect(Collectors.toSet());
        final Set<String> required = new HashSet<>();
        required.addAll(EditorAliasSelectorContract.READ_ALIASES);
        required.addAll(EditorPartTreeSelectorContract.REQUIRED_ALIASES);
        required.addAll(EditorPartInspectorSelectorContract.REQUIRED_ALIASES);
        for (final String alias : required) {
            if (!existingAliases.contains(alias)) {
                selectors.add(StaticSelector.classSelector(alias, "java/lang/Object"));
            }
        }
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of(
                        "cubism.editor-model.read",
                        EditorAliasSelectorContract.CAPABILITY_ID,
                        EditorPartTreeSelectorContract.CAPABILITY_ID,
                        EditorPartInspectorSelectorContract.CAPABILITY_ID),
                selectors,
                Host.class.getClassLoader());
    }

    public static final class Host {
        private static final Host INSTANCE = new Host();
        static Document document;

        public static Host instance() {
            return INSTANCE;
        }

        public Document currentDocument() {
            return document;
        }
    }

    public static final class Document {
        final ModelSource source;

        Document(final ModelSource source) {
            this.source = source;
        }

        public ModelSource modelSource() {
            return source;
        }
    }

    public static final class ModelSource {
        final Model model = new Model();
        final HostId guid = new HostId("model-guid-alias-1");
        final List<PartSource> parts = new ArrayList<>();
        final List<AliasSource> aliases = new ArrayList<>();
        final List<ArtMeshSource> artMeshes = new ArrayList<>();
        int partsCalls;
        int allAliasesCalls;
        int allArtMeshesCalls;

        public Model model() {
            return model;
        }

        public HostId guid() {
            return guid;
        }

        public List<PartSource> parts() {
            partsCalls++;
            return parts;
        }

        public List<AliasSource> allAliases() {
            allAliasesCalls++;
            return aliases;
        }

        public List<ArtMeshSource> allArtMeshes() {
            allArtMeshesCalls++;
            return artMeshes;
        }
    }

    public static final class Model {
        final List<HostPart> parts = new ArrayList<>();
        int partsCalls;

        public List<HostPart> parts() {
            partsCalls++;
            return parts;
        }

        public Object getObject(final HostId id) {
            return null;
        }
    }

    public static final class HostId {
        final String value;

        HostId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static class NamedSource {
        final HostId id;

        NamedSource(final String id) {
            this.id = new HostId(id);
        }

        public HostId id() {
            return id;
        }
    }

    public static final class PartSource {
        final HostId id;
        final List<Object> clipGuids = new ArrayList<>();

        PartSource(final String id) {
            this.id = new HostId(id);
        }

        public HostId id() {
            return id;
        }

        public List<Object> clipGuidList() {
            return clipGuids;
        }
    }

    public static final class HostPart {
        final PartSource source;

        HostPart(final PartSource source) {
            this.source = source;
        }

        public PartSource source() {
            return source;
        }
    }

    public static final class AliasSource extends NamedSource {
        final List<Object> clipGuids = new ArrayList<>();

        AliasSource(final String id) {
            super(id);
        }

        public List<Object> clipGuidList() {
            return clipGuids;
        }
    }

    public static final class ArtMeshSource extends NamedSource {
        final Object guid = new Object();

        ArtMeshSource(final String id) {
            super(id);
        }

        public Object guid() {
            return guid;
        }
    }

    private static final class Fixture {
        final ModelSource source = new ModelSource();
        final Model model = source.model;
        final Document document = new Document(source);
        final ArtMeshSource artA = new ArtMeshSource("ArtMeshA");
        final ArtMeshSource artB = new ArtMeshSource("ArtMeshB");
        final PartSource partMasked = new PartSource("PartMasked");
        final AliasSource aliasEmpty = new AliasSource("AliasEmpty");
        final AliasSource aliasMaskedA = new AliasSource("AliasMaskedA");
        final AliasSource aliasMaskedB = new AliasSource("AliasMaskedB");

        Fixture() {
            source.artMeshes.add(artA);
            source.artMeshes.add(artB);
            partMasked.clipGuids.add(artA.guid);
            aliasMaskedA.clipGuids.add(artA.guid);
            aliasMaskedB.clipGuids.add(artB.guid);
            source.parts.add(partMasked);
            model.parts.add(new HostPart(partMasked));
            source.aliases.add(aliasEmpty);
            source.aliases.add(aliasMaskedA);
            source.aliases.add(aliasMaskedB);
        }

        void resetCounters() {
            source.partsCalls = 0;
            source.allAliasesCalls = 0;
            source.allArtMeshesCalls = 0;
            model.partsCalls = 0;
        }
    }
}
