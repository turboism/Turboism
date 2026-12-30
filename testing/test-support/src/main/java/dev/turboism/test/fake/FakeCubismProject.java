package dev.turboism.test.fake;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake Cubism project. No real Cubism classes are used.
 */
public final class FakeCubismProject {

    private String id;
    private String name;
    private final List<FakeCubismDocument> documents = new ArrayList<>();

    /**
     * Creates a fake Cubism project.
     *
     * @param id project identifier
     * @param name project display name
     */
    public FakeCubismProject(String id, String name) {
        this.id = id;
        this.name = name;
    }

    /**
     * Returns the project identifier.
     *
     * @return project ID
     */
    public String getId() {
        return id;
    }

    /**
     * Sets the project identifier.
     *
     * @param id project ID
     */
    public void setId(String id) {
        this.id = id;
    }

    /**
     * Returns the project display name.
     *
     * @return project name
     */
    public String getName() {
        return name;
    }

    /**
     * Sets the project display name.
     *
     * @param name project name
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Returns the mutable list of documents in this project.
     *
     * @return project documents
     */
    public List<FakeCubismDocument> getDocuments() {
        return documents;
    }

    /**
     * Appends a document to this project.
     *
     * @param document document to add
     */
    public void addDocument(FakeCubismDocument document) {
        documents.add(document);
    }
}
