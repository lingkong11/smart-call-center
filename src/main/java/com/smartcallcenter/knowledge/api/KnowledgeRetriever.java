package com.smartcallcenter.knowledge.api;

import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalRequest;
import com.smartcallcenter.knowledge.api.RetrievalContract.RetrievalResponse;

/** Single entry point for knowledge retrieval; implementations never branch on channel. */
public interface KnowledgeRetriever {

    RetrievalResponse retrieve(RetrievalRequest request);
}
