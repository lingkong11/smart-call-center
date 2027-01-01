package com.smartcallcenter.knowledge;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "callcenter.knowledge")
public class KnowledgeProperties {

    private final Embedding embedding = new Embedding();
    private final Es es = new Es();

    public Embedding getEmbedding() { return embedding; }
    public Es getEs() { return es; }

    public static class Embedding {
        private String endpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1/embeddings";
        private String apiKey = System.getenv("DASHSCOPE_API_KEY");
        private String model = "qwen3.7-text-embedding-flash";
        private int dimension = 1024;
        private int timeoutMs = 150;

        public String getEndpoint() { return endpoint; }
        public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public int getDimension() { return dimension; }
        public void setDimension(int dimension) { this.dimension = dimension; }
        public int getTimeoutMs() { return timeoutMs; }
        public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
    }

    public static class Es {
        private String url = "http://elasticsearch:9200";
        private String index = "knowledge_chunk_v1";
        private int timeoutMs = 200;

        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public String getIndex() { return index; }
        public void setIndex(String index) { this.index = index; }
        public int getTimeoutMs() { return timeoutMs; }
        public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
    }
}
