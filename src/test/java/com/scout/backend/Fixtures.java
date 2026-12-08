package com.scout.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;

final class Fixtures {
    private Fixtures() {}
    static JsonNode read(String resource) throws IOException {
        try (var input = Fixtures.class.getResourceAsStream(resource)) {
            if (input == null) throw new IllegalArgumentException("Missing test fixture");
            return new ObjectMapper().readTree(input);
        }
    }
}
