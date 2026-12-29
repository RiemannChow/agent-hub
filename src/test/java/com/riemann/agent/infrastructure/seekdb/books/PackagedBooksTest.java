package com.riemann.agent.infrastructure.seekdb.books;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class PackagedBooksTest {
    @Test
    void classpathContainsCompleteDemoCatalog() throws Exception {
        var csv = new ClassPathResource("sql/bestsellers_with_categories.csv");
        try (var reader = new InputStreamReader(csv.getInputStream(), StandardCharsets.UTF_8)) {
            assertEquals(550, CsvBookLoader.load(reader).size());
        }
    }
}
