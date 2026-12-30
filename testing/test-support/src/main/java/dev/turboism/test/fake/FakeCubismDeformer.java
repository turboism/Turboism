package dev.turboism.test.fake;

/**
 * Fake Cubism deformer. No real Cubism classes are used.
 */
public final class FakeCubismDeformer {

    private String id;
    private String name;
    private String deformerType;

    /**
     * Creates a fake deformer.
     *
     * @param id deformer identifier
     * @param name display name
     */
    public FakeCubismDeformer(String id, String name) {
        this.id = id;
        this.name = name;
    }

    /**
     * Returns the deformer identifier.
     *
     * @return deformer ID
     */
    public String getId() {
        return id;
    }

    /**
     * Sets the deformer identifier.
     *
     * @param id deformer ID
     */
    public void setId(String id) {
        this.id = id;
    }

    /**
     * Returns the deformer display name.
     *
     * @return deformer name
     */
    public String getName() {
        return name;
    }

    /**
     * Sets the deformer display name.
     *
     * @param name deformer name
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Returns the deformer type string.
     *
     * @return deformer type
     */
    public String getDeformerType() {
        return deformerType;
    }

    /**
     * Sets the deformer type string.
     *
     * @param deformerType deformer type
     */
    public void setDeformerType(String deformerType) {
        this.deformerType = deformerType;
    }
}
