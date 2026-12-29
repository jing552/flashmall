package com.flashmall.ai.knowledge;

import java.util.ArrayList;
import java.util.List;

public final class AiKnowledgeChunker {

    private AiKnowledgeChunker() {
    }

    public static List<String> split(String content, int chunkSize, int overlap) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        String text = content.replace("\r\n", "\n").replace('\r', '\n').trim();
        int size = Math.max(1, chunkSize);
        if (text.length() <= size) {
            return List.of(text);
        }
        int overlapSize = Math.max(0, Math.min(overlap, size - 1));
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + size);
            if (end < text.length()) {
                int newline = text.lastIndexOf('\n', end - 1);
                if (newline > start + size / 2) {
                    end = newline;
                }
            }
            String piece = text.substring(start, end).trim();
            if (!piece.isEmpty()) {
                chunks.add(piece);
            }
            if (end >= text.length()) {
                break;
            }
            start = Math.max(end - overlapSize, start + 1);
        }
        return chunks;
    }
}
