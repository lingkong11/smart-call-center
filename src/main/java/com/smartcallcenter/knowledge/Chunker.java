package com.smartcallcenter.knowledge;

import java.util.ArrayList;
import java.util.List;

/** Splits txt/md text into overlapping chunks along paragraph boundaries. */
public final class Chunker {

    public static final int TARGET_CHARS = 1800;
    public static final int OVERLAP_CHARS = 200;

    private Chunker() {
    }

    public record Chunk(int index, String content) {
    }

    public static List<Chunk> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = text.replace("\r\n", "\n").trim();
        List<Chunk> result = new ArrayList<>();
        int start = 0;
        while (start < normalized.length()) {
            int end = Math.min(normalized.length(), start + TARGET_CHARS);
            if (end < normalized.length()) {
                int boundary = normalized.lastIndexOf("\n\n", end);
                if (boundary > start + TARGET_CHARS / 2) {
                    end = boundary + 2;
                }
            }
            String piece = normalized.substring(start, end).trim();
            if (!piece.isEmpty()) {
                result.add(new Chunk(result.size(), piece));
            }
            if (end >= normalized.length()) {
                break;
            }
            start = Math.max(start + 1, end - OVERLAP_CHARS);
        }
        return result;
    }
}
