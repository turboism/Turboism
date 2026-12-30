package dev.turboism.test.fake;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake Cubism model. No real Cubism classes are used.
 */
public final class FakeCubismModel {

    private String id;
    private String name;
    private final List<FakeCubismParameter> parameters = new ArrayList<>();
    private final List<FakeCubismArtMesh> artMeshes = new ArrayList<>();
    private final List<FakeCubismDeformer> deformers = new ArrayList<>();

    /**
     * Creates a fake Cubism model.
     *
     * @param id model identifier
     * @param name model display name
     */
    public FakeCubismModel(String id, String name) {
        this.id = id;
        this.name = name;
    }

    /**
     * Returns the model identifier.
     *
     * @return model ID
     */
    public String getId() {
        return id;
    }

    /**
     * Sets the model identifier.
     *
     * @param id model ID
     */
    public void setId(String id) {
        this.id = id;
    }

    /**
     * Returns the model display name.
     *
     * @return model name
     */
    public String getName() {
        return name;
    }

    /**
     * Sets the model display name.
     *
     * @param name model name
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Returns the mutable list of parameters.
     *
     * @return model parameters
     */
    public List<FakeCubismParameter> getParameters() {
        return parameters;
    }

    /**
     * Appends a parameter to this model.
     *
     * @param parameter parameter to add
     */
    public void addParameter(FakeCubismParameter parameter) {
        parameters.add(parameter);
    }

    /**
     * Returns the mutable list of art meshes.
     *
     * @return model art meshes
     */
    public List<FakeCubismArtMesh> getArtMeshes() {
        return artMeshes;
    }

    /**
     * Appends an art mesh to this model.
     *
     * @param artMesh art mesh to add
     */
    public void addArtMesh(FakeCubismArtMesh artMesh) {
        artMeshes.add(artMesh);
    }

    /**
     * Returns the mutable list of deformers.
     *
     * @return model deformers
     */
    public List<FakeCubismDeformer> getDeformers() {
        return deformers;
    }

    /**
     * Appends a deformer to this model.
     *
     * @param deformer deformer to add
     */
    public void addDeformer(FakeCubismDeformer deformer) {
        deformers.add(deformer);
    }
}
