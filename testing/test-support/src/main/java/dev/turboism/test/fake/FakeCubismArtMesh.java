package dev.turboism.test.fake;

/**
 * Fake Cubism art mesh. No real Cubism classes are used.
 */
public final class FakeCubismArtMesh {

    private String id;
    private String name;
    private int drawOrder;
    private float opacity;

    /**
     * Creates a fake art mesh.
     *
     * @param id art mesh identifier
     * @param name display name
     */
    public FakeCubismArtMesh(String id, String name) {
        this.id = id;
        this.name = name;
    }

    /**
     * Returns the art mesh identifier.
     *
     * @return art mesh ID
     */
    public String getId() {
        return id;
    }

    /**
     * Sets the art mesh identifier.
     *
     * @param id art mesh ID
     */
    public void setId(String id) {
        this.id = id;
    }

    /**
     * Returns the art mesh display name.
     *
     * @return art mesh name
     */
    public String getName() {
        return name;
    }

    /**
     * Sets the art mesh display name.
     *
     * @param name art mesh name
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Returns the draw order.
     *
     * @return draw order value
     */
    public int getDrawOrder() {
        return drawOrder;
    }

    /**
     * Sets the draw order.
     *
     * @param drawOrder draw order value
     */
    public void setDrawOrder(int drawOrder) {
        this.drawOrder = drawOrder;
    }

    /**
     * Returns the opacity.
     *
     * @return opacity value
     */
    public float getOpacity() {
        return opacity;
    }

    /**
     * Sets the opacity.
     *
     * @param opacity opacity value
     */
    public void setOpacity(float opacity) {
        this.opacity = opacity;
    }
}
