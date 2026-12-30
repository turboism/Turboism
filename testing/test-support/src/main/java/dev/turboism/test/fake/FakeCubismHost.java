package dev.turboism.test.fake;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake Cubism host for first-phase testing. No real Cubism classes are used.
 */
public final class FakeCubismHost {

    private boolean running;
    private final List<FakeCubismProject> projects = new ArrayList<>();
    private String activeProjectId;
    private FakeCubismDocument activeDocument;
    private FakeCubismModel activeModel;
    private final FakeCubismSelection selection = new FakeCubismSelection();
    private long invalidationToken;

    /** Creates a stopped fake host with an empty project list and selection. */
    public FakeCubismHost() {
        selection.setChangeListener(this::bumpInvalidationToken);
    }

    /** Marks the fake host as running and advances the invalidation token. */
    public void start() {
        running = true;
        bumpInvalidationToken();
    }

    /** Marks the fake host as stopped and advances the invalidation token. */
    public void stop() {
        running = false;
        bumpInvalidationToken();
    }

    /**
     * Reports whether the fake host is currently running.
     *
     * @return {@code true} if running
     */
    public boolean isRunning() {
        return running;
    }

    /**
     * Returns the mutable list of open projects.
     *
     * @return open projects
     */
    public List<FakeCubismProject> getProjects() {
        return projects;
    }

    /**
     * Adds a project and advances the invalidation token.
     *
     * @param project project to add
     */
    public void addProject(FakeCubismProject project) {
        projects.add(project);
        bumpInvalidationToken();
    }

    /** Removes all open projects and advances the invalidation token. */
    public void clearProjects() {
        projects.clear();
        bumpInvalidationToken();
    }

    /**
     * Returns the identifier of the active project.
     *
     * @return active project ID, or {@code null}
     */
    public String getActiveProjectId() {
        return activeProjectId;
    }

    /**
     * Sets the active project identifier and advances the invalidation token.
     *
     * @param activeProjectId active project ID
     */
    public void setActiveProjectId(String activeProjectId) {
        this.activeProjectId = activeProjectId;
        bumpInvalidationToken();
    }

    /**
     * Resolves the active project by {@link #getActiveProjectId()}.
     *
     * @return matching active project, or {@code null} if none matches
     */
    public FakeCubismProject getActiveProject() {
        if (activeProjectId == null) {
            return null;
        }
        for (FakeCubismProject project : projects) {
            if (activeProjectId.equals(project.getId())) {
                return project;
            }
        }
        return null;
    }

    /**
     * Returns the active document.
     *
     * @return active document, or {@code null}
     */
    public FakeCubismDocument getActiveDocument() {
        return activeDocument;
    }

    /**
     * Sets the active document and advances the invalidation token.
     *
     * @param activeDocument active document
     */
    public void setActiveDocument(FakeCubismDocument activeDocument) {
        this.activeDocument = activeDocument;
        bumpInvalidationToken();
    }

    /**
     * Returns the active model.
     *
     * @return active model, or {@code null}
     */
    public FakeCubismModel getActiveModel() {
        return activeModel;
    }

    /**
     * Sets the active model and advances the invalidation token.
     *
     * @param activeModel active model
     */
    public void setActiveModel(FakeCubismModel activeModel) {
        this.activeModel = activeModel;
        bumpInvalidationToken();
    }

    /**
     * Returns the selection model for this host.
     *
     * @return host selection state
     */
    public FakeCubismSelection getSelection() {
        return selection;
    }

    /**
     * Adds an object identifier to the selection.
     *
     * @param id identifier to select
     */
    public void select(String id) {
        selection.select(id);
    }

    /**
     * Removes an object identifier from the selection.
     *
     * @param id identifier to deselect
     */
    public void deselect(String id) {
        selection.deselect(id);
    }

    /** Clears all selected object identifiers. */
    public void clearSelection() {
        selection.clear();
    }

    /**
     * Returns the current monotonic invalidation token.
     *
     * @return invalidation token value
     */
    public long getInvalidationToken() {
        return invalidationToken;
    }

    /** Increments the invalidation token. */
    public void bumpInvalidationToken() {
        invalidationToken++;
    }
}
