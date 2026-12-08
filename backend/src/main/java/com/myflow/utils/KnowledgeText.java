package com.myflow.utils;

import com.myflow.entity.KnowledgeDocument;
import com.myflow.exception.BusinessException;

import java.util.*;
import java.util.regex.Pattern;

/** 文本分段与分词均在本地执行，不调用模型。 */
public final class KnowledgeText {
    public static final int CHUNK_SIZE = 1200, OVERLAP = 200;
    private static final Pattern WORD = Pattern.compile("[\\p{IsHan}]+|[A-Za-z0-9_]+");

    private KnowledgeText() {}

    public static List<String> terms(String text) {
        List<String> result = new ArrayList<>();
        var matcher = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            int[] points = matcher.group().codePoints().toArray();
            if (Character.UnicodeScript.of(points[0]) == Character.UnicodeScript.HAN) {
                // 连续中文拆成重叠双字词，例如“启动后端”→“启动、动后、后端”。
                if (points.length == 1) result.add(new String(points, 0, 1));
                for (int i = 0; i + 1 < points.length; i++) result.add(new String(points, i, 2));
            } else if (points.length <= 100) {
                result.add(matcher.group());
            }
        }
        return result;
    }

    public static Map<String, Integer> frequencies(List<String> terms) {
        // MySQL 倒排表一词一行，重复词累计频次；查询时只接受参数绑定的词列表。
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String term : terms) counts.merge(term, 1, Integer::sum);
        return counts;
    }

    public static List<KnowledgeDocument.Chunk> split(String documentId, String text) {
        List<KnowledgeDocument.Chunk> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + CHUNK_SIZE);
            if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            String part = text.substring(start, end);
            if (!part.isBlank()) {
                var chunk = new KnowledgeDocument.Chunk();
                chunk.setDocumentId(documentId);
                chunk.setChunkIndex(chunks.size() + 1);
                chunk.setId(documentId + ":" + chunk.getChunkIndex());
                chunk.setStartLine(lineAt(text, start));
                chunk.setEndLine(lineAt(text, end - 1));
                chunk.setContent(part);
                chunks.add(chunk);
            }
            if (end == text.length()) break;
            start = end - OVERLAP;
            if (Character.isLowSurrogate(text.charAt(start))) start--;
        }
        return chunks;
    }

    private static int lineAt(String text, int position) {
        int line = 1;
        for (int i = 0; i < position; i++) if (text.charAt(i) == '\n') line++;
        return line;
    }
}
