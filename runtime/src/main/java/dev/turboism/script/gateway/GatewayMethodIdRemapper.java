package dev.turboism.script.gateway;

/**
 * Package-private collaborator translating version-skewed Python worker SDK method IDs to host
 * dispatch table IDs for {@link PythonSdkGatewaySession}.
 */
final class GatewayMethodIdRemapper {

    private final int[] methodIdRemap;
    private final String[] remappedMemberKeys;

    GatewayMethodIdRemapper(final int[] methodIdRemap, final String[] remappedMemberKeys) {
        this.methodIdRemap = methodIdRemap == null ? null : methodIdRemap.clone();
        this.remappedMemberKeys = remappedMemberKeys == null ? null : remappedMemberKeys.clone();
    }

    boolean isActive() {
        return methodIdRemap != null;
    }

    int translate(final int incomingMethodId) {
        if (methodIdRemap == null) {
            return incomingMethodId;
        }
        if (incomingMethodId < 0 || incomingMethodId >= methodIdRemap.length) {
            throw new IllegalArgumentException(
                    "Unmapped SDK methodId " + incomingMethodId + " (remap table size: " + methodIdRemap.length + ")");
        }
        final int hostMethodId = methodIdRemap[incomingMethodId];
        if (hostMethodId < 0) {
            final String missingKey = (remappedMemberKeys != null
                            && incomingMethodId < remappedMemberKeys.length
                            && remappedMemberKeys[incomingMethodId] != null
                            && !remappedMemberKeys[incomingMethodId].isEmpty())
                    ? remappedMemberKeys[incomingMethodId]
                    : ("#" + incomingMethodId);
            throw new IllegalArgumentException("SDK member is not available in this host runtime: " + missingKey);
        }
        return hostMethodId;
    }
}
