package dev.turboism.adapter.cubism.editor.history.decoder.swing;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Per-decode traversal budget and live-post-state withholding state for recursive Swing undo
 * decoding.
 */
public final class SwingUndoDecodeBudget {

    private final int maxDepth;
    private final int maxNodes;
    private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> withheldLivePostState = Collections.newSetFromMap(new IdentityHashMap<>());
    private int nodes;
    private boolean writeScanCompleted;
    private boolean allLivePostStateWithheld;

    /**
     * Creates a bounded decode budget.
     *
     * @param maxDepth maximum recursive nesting depth allowed
     * @param maxNodes maximum total edit nodes visited
     */
    public SwingUndoDecodeBudget(final int maxDepth, final int maxNodes) {
        this.maxDepth = maxDepth;
        this.maxNodes = maxNodes;
    }

    /**
     * Attempts to enter {@code node} at {@code depth}, returning {@code false} if depth/node limits
     * are exceeded or {@code node} was already visited.
     *
     * @param node edit node to enter
     * @param depth current recursion depth
     * @return {@code true} if entry is permitted
     */
    public boolean enter(final Object node, final int depth) {
        if (depth > maxDepth || nodes >= maxNodes || !visited.add(node)) {
            return false;
        }
        nodes++;
        return true;
    }

    /**
     * Returns an identity-based copy of currently visited nodes.
     *
     * @return identity set copy of visited nodes
     */
    public Set<Object> copyVisited() {
        final Set<Object> copy = Collections.newSetFromMap(new IdentityHashMap<>());
        copy.addAll(visited);
        return copy;
    }

    /**
     * Returns the number of nodes entered so far.
     *
     * @return entered node count
     */
    public int nodeCount() {
        return nodes;
    }

    /**
     * Returns whether the compound write-footprint pre-scan has already been completed.
     *
     * @return {@code true} if write scan completed
     */
    public boolean isWriteScanCompleted() {
        return writeScanCompleted;
    }

    /** Marks the compound write-footprint pre-scan as completed. */
    public void markWriteScanCompleted() {
        this.writeScanCompleted = true;
    }

    /** Withholds live-target post-state reads for all edits in this decode traversal. */
    public void withholdAllLivePostState() {
        this.allLivePostStateWithheld = true;
    }

    /**
     * Withholds live-target post-state reads for {@code edit}.
     *
     * @param edit edit whose live-target post-state read should be withheld
     */
    public void withholdLivePostState(final Object edit) {
        if (edit != null) {
            this.withheldLivePostState.add(edit);
        }
    }

    /**
     * Reports whether live-target post-state reads are withheld for {@code edit}.
     *
     * @param edit edit to check
     * @return {@code true} if live-target post-state reads are withheld
     */
    public boolean isLivePostStateWithheld(final Object edit) {
        return allLivePostStateWithheld || withheldLivePostState.contains(edit);
    }
}
