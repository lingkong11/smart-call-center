package com.smartcallcenter.ai.core;

import com.smartcallcenter.common.Cancellation;

import java.util.List;
import java.util.Map;

/** Completes one conversational turn with optional tool calling. */
public interface LlmClient {

    Reply complete(List<Message> messages, Map<String, ToolSpec> tools, Cancellation cancellation);

    record Message(String role, String content) {
    }

    record ToolSpec(String name, String description, String parametersJson) {
    }

    record Reply(String text, String toolName, String toolArgs) {
    }
}
