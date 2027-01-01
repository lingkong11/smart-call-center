package com.smartcallcenter;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Static guard for the four-layer dependency direction and extension-point inversion. */
class ArchitectureBoundaryTest {

    @Test
    void corePackagesDoNotDependOnChannelOrPresentationTypes() throws Exception {
        List<String> forbidden = List.of(
                "com.smartcallcenter.call.", "com.smartcallcenter.media.",
                "com.smartcallcenter.ai.voice.", "com.smartcallcenter.ai.channel.",
                "com.smartcallcenter.store.entity.", "com.smartcallcenter.store.mapper.",
                "com.smartcallcenter.web.");
        for (String file : List.of("ai/core/LlmClient.java", "ai/core/OfflineLlmClient.java",
                "ai/core/OpenAiLlmClient.java", "ai/core/RetrievalAugmentor.java",
                "ai/core/IntentParser.java", "ai/core/AgentLoop.java",
                "ai/core/ConversationEngine.java", "ai/core/TurnMetricsSink.java",
                "common/Cancellation.java")) {
            String source = read(file);
            for (String token : forbidden) {
                assertFalse(source.contains("import " + token),
                        file + " must not import " + token);
            }
        }
    }

    @Test
    void knowledgeAndAiCoreNeverDependOnChannelMediaOrStoreImplementations() throws Exception {
        List<String> forbidden = List.of(
                "com.smartcallcenter.call.", "com.smartcallcenter.media.",
                "com.smartcallcenter.ai.voice.", "com.smartcallcenter.ai.channel.",
                "com.smartcallcenter.store.entity.", "com.smartcallcenter.store.mapper.",
                "com.smartcallcenter.web.");
        for (String file : List.of(
                "knowledge/HybridRetriever.java", "knowledge/KnowledgeService.java",
                "knowledge/PgVectorSearch.java", "knowledge/EsBm25Search.java",
                "knowledge/RrfFuser.java", "knowledge/EsIndexClient.java",
                "knowledge/EmbeddingClient.java", "knowledge/api/NoOpKnowledgeRetriever.java")) {
            String source = read(file);
            for (String token : forbidden) {
                assertFalse(source.contains("import " + token),
                        file + " must not import " + token);
            }
        }
    }

    @Test
    void coreOrchestrationImportsOnlyTrunkAndPolicyInterfaces() throws Exception {
        for (String file : List.of("call/CallSession.java", "call/SessionRegistry.java",
                "media/AudioForkEndpoint.java", "ai/AiClientFactory.java")) {
            String source = read(file);
            assertFalse(source.contains("trunk.LocalExtensionProvider"), file);
            assertFalse(source.contains("policy.AllowAllPolicy"), file);
        }
        assertTrue(read("call/SessionRegistry.java").contains("implements SessionStore"));
    }

    private static String read(String relative) throws Exception {
        return Files.readString(Path.of("src/main/java/com/smartcallcenter", relative), StandardCharsets.UTF_8);
    }
}
