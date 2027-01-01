package dev.turboism.adapter.cubism.customtree;

import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.compat.CubismVersionAdapter.VersionFacts;

/**
 * Reviewed obfuscated member names on the shared Cubism tree-node base class.
 *
 * @param getUserObjectMethod obfuscated method name for reading a node's user object
 * @param setUserObjectMethod obfuscated method name for setting a node's user object
 * @param setGuidMethod obfuscated method name for assigning a node's GUID
 * @param getChildrenMethod obfuscated method name for reading child nodes
 * @param setChildrenMethod obfuscated method name for replacing child nodes
 * @param setNameMethod obfuscated method name for setting a node's display name
 * @param setVisibleMethod obfuscated method name for toggling a node's visibility
 * @param setLockedMethod obfuscated method name for toggling a node's lock state
 * @param setIdMethod obfuscated method name for assigning a node's identifier
 */
public record TreeNodeSelectors(
        String getUserObjectMethod,
        String setUserObjectMethod,
        String setGuidMethod,
        String getChildrenMethod,
        String setChildrenMethod,
        String setNameMethod,
        String setVisibleMethod,
        String setLockedMethod,
        String setIdMethod) {

    /** Reviewed JSON key for {@link #getUserObjectMethod()}. */
    public static final String GET_USER_OBJECT_KEY = "nodeGetUserObjectMethod";

    /** Reviewed JSON key for {@link #setUserObjectMethod()}. */
    public static final String SET_USER_OBJECT_KEY = "nodeSetUserObjectMethod";

    /** Reviewed JSON key for {@link #setGuidMethod()}. */
    public static final String SET_GUID_KEY = "nodeSetGuidMethod";

    /** Reviewed JSON key for {@link #getChildrenMethod()}. */
    public static final String GET_CHILDREN_KEY = "nodeGetChildrenMethod";

    /** Reviewed JSON key for {@link #setChildrenMethod()}. */
    public static final String SET_CHILDREN_KEY = "nodeSetChildrenMethod";

    /** Reviewed JSON key for {@link #setNameMethod()}. */
    public static final String SET_NAME_KEY = "nodeSetNameMethod";

    /** Reviewed JSON key for {@link #setVisibleMethod()}. */
    public static final String SET_VISIBLE_KEY = "nodeSetVisibleMethod";

    /** Reviewed JSON key for {@link #setLockedMethod()}. */
    public static final String SET_LOCKED_KEY = "nodeSetLockedMethod";

    /** Reviewed JSON key for {@link #setIdMethod()}. */
    public static final String SET_ID_KEY = "nodeSetIdMethod";

    /**
     * Validates that all reviewed tree-node selector method names are non-blank.
     *
     * @param getUserObjectMethod obfuscated method name for reading a node's user object
     * @param setUserObjectMethod obfuscated method name for setting a node's user object
     * @param setGuidMethod obfuscated method name for assigning a node's GUID
     * @param getChildrenMethod obfuscated method name for reading child nodes
     * @param setChildrenMethod obfuscated method name for replacing child nodes
     * @param setNameMethod obfuscated method name for setting a node's display name
     * @param setVisibleMethod obfuscated method name for toggling a node's visibility
     * @param setLockedMethod obfuscated method name for toggling a node's lock state
     * @param setIdMethod obfuscated method name for assigning a node's identifier
     */
    public TreeNodeSelectors {
        getUserObjectMethod = Requirements.text(getUserObjectMethod, GET_USER_OBJECT_KEY);
        setUserObjectMethod = Requirements.text(setUserObjectMethod, SET_USER_OBJECT_KEY);
        setGuidMethod = Requirements.text(setGuidMethod, SET_GUID_KEY);
        getChildrenMethod = Requirements.text(getChildrenMethod, GET_CHILDREN_KEY);
        setChildrenMethod = Requirements.text(setChildrenMethod, SET_CHILDREN_KEY);
        setNameMethod = Requirements.text(setNameMethod, SET_NAME_KEY);
        setVisibleMethod = Requirements.text(setVisibleMethod, SET_VISIBLE_KEY);
        setLockedMethod = Requirements.text(setLockedMethod, SET_LOCKED_KEY);
        setIdMethod = Requirements.text(setIdMethod, SET_ID_KEY);
    }

    /**
     * Loads the 9 reviewed tree-node selector method names from {@code facts}.
     *
     * @param facts reviewed per-version target-class facts
     * @return validated {@link TreeNodeSelectors} instance
     */
    public static TreeNodeSelectors fromFacts(final VersionFacts facts) {
        return new TreeNodeSelectors(
                facts.value(GET_USER_OBJECT_KEY),
                facts.value(SET_USER_OBJECT_KEY),
                facts.value(SET_GUID_KEY),
                facts.value(GET_CHILDREN_KEY),
                facts.value(SET_CHILDREN_KEY),
                facts.value(SET_NAME_KEY),
                facts.value(SET_VISIBLE_KEY),
                facts.value(SET_LOCKED_KEY),
                facts.value(SET_ID_KEY));
    }
}
