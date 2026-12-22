package dev.turboism.distribution.record;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.io.StrictUtf8;
import dev.turboism.runtime.json.RuntimeJson;
import java.nio.charset.CharacterCodingException;

final class ProtocolStrictJson {
    private static final ObjectMapper JSON = mapper();

    private ProtocolStrictJson() {}

    static JsonNode parse(byte[] input) {
        try {
            return JSON.readTree(input);
        } catch (Exception exception) {
            return null;
        }
    }

    static String decode(byte[] input) throws CharacterCodingException {
        return StrictUtf8.decodeStrict(input);
    }

    static boolean hasBom(byte[] input) {
        return StrictUtf8.hasBom(input);
    }

    private static ObjectMapper mapper() {
        return RuntimeJson.strict();
    }
}
