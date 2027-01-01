package com.smartcallcenter.web;

import com.smartcallcenter.knowledge.KnowledgeService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Versioned knowledge base management endpoints. */
@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeController {

    public record IngestRequest(String docKey, String title, String content) {
    }

    private final KnowledgeService knowledge;

    public KnowledgeController(KnowledgeService knowledge) {
        this.knowledge = knowledge;
    }

    @PostMapping("/docs")
    public KnowledgeService.IngestResult ingest(@RequestBody IngestRequest request) {
        return knowledge.ingest(request.docKey(), request.title(), request.content());
    }

    @PostMapping("/docs/{docId}/reindex")
    public KnowledgeService.ReindexResult reindex(@PathVariable long docId) {
        return knowledge.reindex(docId);
    }

    @PostMapping("/reindex")
    public Map<String, Integer> reindexAll() {
        return Map.of("reindexed", knowledge.reindexAll());
    }
}
