package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import java.util.List;

/**
 * Compiled monomorphic host accessor contract for hot keyform grid and binding lookups.
 */
public interface KeyformOps {

    /**
     * Returns the list of parameter bindings on {@code grid}.
     *
     * @param grid the grid
     * @return the grid get keyform bindings
     */
    List<?> gridGetKeyformBindings(Object grid);

    /**
     * Returns the flat list of keyforms on {@code grid}.
     *
     * @param grid the grid
     * @return the grid get keyforms on grid
     */
    List<?> gridGetKeyformsOnGrid(Object grid);

    /**
     * Returns the parameter guid bound to {@code binding}.
     *
     * @param binding the binding
     * @return the binding get parameter guid
     */
    Object bindingGetParameterGuid(Object binding);

    /**
     * Returns the parameter source bound to {@code binding}.
     *
     * @param binding the binding
     * @return the binding get parameter
     */
    Object bindingGetParameter(Object binding);

    /**
     * Returns the list of key values on {@code binding}.
     *
     * @param binding the binding
     * @return the binding get keys
     */
    List<?> bindingGetKeys(Object binding);

    /**
     * Returns whether {@code paramSource} enables repeat wrapping.
     *
     * @param paramSource the param source
     * @return {@code true} if param source is repeat succeeds
     */
    boolean paramSourceIsRepeat(Object paramSource);

    /**
     * Returns the minimum range limit on {@code paramSource}.
     *
     * @param paramSource the param source
     * @return the param source get range min
     */
    float paramSourceGetRangeMin(Object paramSource);

    /**
     * Returns the maximum range limit on {@code paramSource}.
     *
     * @param paramSource the param source
     * @return the param source get range max
     */
    float paramSourceGetRangeMax(Object paramSource);

    /**
     * Returns the key snap epsilon on {@code paramSource}.
     *
     * @param paramSource the param source
     * @return the param source get snap epsilon
     */
    float paramSourceGetSnapEpsilon(Object paramSource);

    /**
     * Looks up a parameter instance in {@code paramSet} by {@code paramGuid}.
     *
     * @param paramSet the param set
     * @param paramGuid the param guid
     * @return the param set get
     */
    Object paramSetGet(Object paramSet, Object paramGuid);

    /**
     * Reads the current scalar value on {@code param}.
     *
     * @param param the param
     * @return the param get value
     */
    float paramGetValue(Object param);
}
