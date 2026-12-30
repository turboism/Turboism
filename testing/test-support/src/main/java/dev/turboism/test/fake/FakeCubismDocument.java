package dev.turboism.test.fake;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake Cubism document. No real Cubism classes are used.
 */
public final class FakeCubismDocument {

    private String id;
    private String name;
    private final List<FakeCubismModel> models = new ArrayList<>();

    /**
     * Creates a fake Cubism document.
     *
     * @param id document identifier
     * @param name document display name
     */
    public FakeCubismDocument(String id, String name) {
        this.id = id;
        this.name = name;
    }

    /**
     * Returns the document identifier.
     *
     * @return document ID
     */
    public String getId() {
        return id;
    }

    /**
     * Sets the document identifier.
     *
     * @param id document ID
     */
    public void setId(String id) {
        this.id = id;
    }

    /**
     * Returns the document display name.
     *
     * @return document name
     */
    public String getName() {
        return name;
    }

    /**
     * Sets the document display name.
     *
     * @param name document name
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Returns the mutable list of models contained in this document.
     *
     * @return document models
     */
    public List<FakeCubismModel> getModels() {
        return models;
    }

    /**
     * Appends a model to this document.
     *
     * @param model model to add
     */
    public void addModel(FakeCubismModel model) {
        models.add(model);
    }
}
