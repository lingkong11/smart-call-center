package com.smartcallcenter.web;

import com.smartcallcenter.knowledge.api.KnowledgeRetriever;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalResponse;
import com.smartcallcenter.knowledge.api.RetrievalRequestNormalizer;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class RetrievalController {

    private final KnowledgeRetriever retriever;
    private final RetrievalRequestNormalizer normalizer;

    public RetrievalController(KnowledgeRetriever retriever, RetrievalRequestNormalizer normalizer) {
        this.retriever = retriever;
        this.normalizer = normalizer;
    }

    @PostMapping("/retrieval")
    public RetrievalResponse retrieve(@RequestBody RetrievalRequest request) {
        return retriever.retrieve(normalizer.normalize(request));
    }
}
