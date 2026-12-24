package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/** Read-only projection of one model image group (a texture-grouping node). */
@CubismEditor
public interface ModelImageGroup {

    /**
     * Returns the group's display name.
     *
     * @return the group name
     */
    String groupName();

    /**
     * Returns the group's free-form memo text.
     *
     * @return the memo
     */
    String memo();

    /**
     * Returns the image entries in this group, in host order.
     *
     * @return the model images
     */
    List<ModelImageEntry> modelImages();
}
