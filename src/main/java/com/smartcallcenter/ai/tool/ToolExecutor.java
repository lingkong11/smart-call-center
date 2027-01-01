package com.smartcallcenter.ai.tool;

/** Channel-neutral tool execution boundary; implementations live outside ai.core. */
public interface ToolExecutor {

    String invoke(String name, String argsJson);
}
