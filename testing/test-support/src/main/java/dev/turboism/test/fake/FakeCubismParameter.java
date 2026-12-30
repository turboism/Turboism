package dev.turboism.test.fake;

/**
 * Fake Cubism parameter. No real Cubism classes are used.
 */
public final class FakeCubismParameter {

    private String id;
    private String name;
    private float value;
    private float defaultValue;
    private float minValue;
    private float maxValue;

    /**
     * Creates a fake Cubism parameter.
     *
     * @param id parameter identifier
     * @param name parameter display name
     */
    public FakeCubismParameter(String id, String name) {
        this.id = id;
        this.name = name;
    }

    /**
     * Returns the parameter identifier.
     *
     * @return parameter ID
     */
    public String getId() {
        return id;
    }

    /**
     * Sets the parameter identifier.
     *
     * @param id parameter ID
     */
    public void setId(String id) {
        this.id = id;
    }

    /**
     * Returns the parameter display name.
     *
     * @return parameter name
     */
    public String getName() {
        return name;
    }

    /**
     * Sets the parameter display name.
     *
     * @param name parameter name
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Returns the current parameter value.
     *
     * @return current value
     */
    public float getValue() {
        return value;
    }

    /**
     * Sets the current parameter value.
     *
     * @param value current value
     */
    public void setValue(float value) {
        this.value = value;
    }

    /**
     * Returns the default parameter value.
     *
     * @return default value
     */
    public float getDefaultValue() {
        return defaultValue;
    }

    /**
     * Sets the default parameter value.
     *
     * @param defaultValue default value
     */
    public void setDefaultValue(float defaultValue) {
        this.defaultValue = defaultValue;
    }

    /**
     * Returns the minimum parameter value.
     *
     * @return minimum value
     */
    public float getMinValue() {
        return minValue;
    }

    /**
     * Sets the minimum parameter value.
     *
     * @param minValue minimum value
     */
    public void setMinValue(float minValue) {
        this.minValue = minValue;
    }

    /**
     * Returns the maximum parameter value.
     *
     * @return maximum value
     */
    public float getMaxValue() {
        return maxValue;
    }

    /**
     * Sets the maximum parameter value.
     *
     * @param maxValue maximum value
     */
    public void setMaxValue(float maxValue) {
        this.maxValue = maxValue;
    }
}
