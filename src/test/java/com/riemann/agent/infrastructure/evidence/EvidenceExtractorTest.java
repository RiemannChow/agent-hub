package com.riemann.agent.infrastructure.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class EvidenceExtractorTest {

    private final EvidenceExtractor extractor = new EvidenceExtractor();

    @Test
    void extractsSqlTableAndObservedNumbers() {
        EvidenceGraph graph =
                extractor.extract(
                        "run-1",
                        "u1",
                        "How many books?",
                        "seek_sql_query",
                        "{\"sql\":\"SELECT count FROM book_info WHERE year=2024\"}",
                        "{\"type\":\"chart\",\"values\":[240,310]}");

        assertEquals("SQL", graph.refs().get(0).sourceType());
        assertEquals("book_info", graph.refs().get(0).table());
        assertTrue(graph.refs().get(0).sql().contains("book_info"));
        assertEquals(List.of("240", "310"), graph.refs().stream().map(r -> r.value()).toList());
        assertEquals(16, graph.refs().get(0).dataSnapshotHash().length());
        assertFalse(graph.refs().get(0).refId().isBlank());
    }

    @Test
    void producesStableIdsForTheSameInvocation() {
        EvidenceGraph first =
                extractor.extract("run-1", "u1", "q", "seek_book_search", "{}", "{\"values\":[7]}");
        EvidenceGraph second =
                extractor.extract("run-1", "u1", "q", "seek_book_search", "{}", "{\"values\":[7]}");

        assertEquals(first.graphId(), second.graphId());
        assertEquals(first.refs().get(0).refId(), second.refs().get(0).refId());
    }

    @Test
    void diffsNumbersBetweenTwoAnswers() {
        EvidenceExtractor.AnswerDiff diff =
                extractor.diff("How many books?", "There are 550 books.", "There are 560 books.");

        assertFalse(diff.same());
        assertEquals(List.of("560"), diff.addedNumbers());
        assertEquals(List.of("550"), diff.removedNumbers());

        EvidenceExtractor.AnswerDiff same =
                extractor.diff("How many books?", "There are 550.", "There are 550 books.");
        assertTrue(same.same());
    }

    @Test
    void scopesGraphsToTheirOwner() {
        EvidenceStore store = new InMemoryEvidenceStore(8);
        EvidenceService service = new EvidenceService(extractor, store);
        service.record("run-1", "u1", "q", "seek_sql_query", "{}", "{\"values\":[1]}");

        assertTrue(service.byRun("run-1", "u1").size() == 1);
        assertTrue(service.byRun("run-1", "u2").isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> service.view(service.byRun("run-1", "u1").get(0).graphId(), "u2"));
    }
}
