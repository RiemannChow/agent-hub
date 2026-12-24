package com.riemann.agent.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CacheDimensionsTest {

    @Test
    void fingerprintUsesNaturalToolNameOrderAcrossProcesses() {
        var tools = new LinkedHashMap<String, String>();
        tools.put("seek_sql_query", "1.0.0");
        tools.put("ob_cypher", "1.0.0");
        tools.put("save_memory", "2.0.0");

        var dimensions = new CacheDimensions("v1", tools, "cfg-1");
        var reversed = new CacheDimensions("v1", tools.reversed(), "cfg-1");
        tools.clear();

        // A fixed fixture catches changes in iteration order between JVMs.
        assertEquals("975dffebf9b8600b", dimensions.fingerprint());
        assertEquals(dimensions.fingerprint(), reversed.fingerprint());
        assertThrows(UnsupportedOperationException.class, () -> dimensions.toolVersions().clear());
    }

    @Test
    void emptyAndSingleToolFingerprintsKeepTheirExistingFormat() {
        assertEquals("2fa0760b92c213d8", new CacheDimensions(null, null, null).fingerprint());
        var single = new CacheDimensions("v1", Map.of("seek_sql_query", "1.0.0"), "cfg-1");
        assertEquals("ed50990934908a01", single.fingerprint());
    }
}
