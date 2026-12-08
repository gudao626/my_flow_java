package com.myflow.utils;

import java.util.Arrays;
import java.util.List;

/**
 * 轻量、可复现的本地向量编码器。
 *
 * <p>它把词项通过哈希映射到固定维度，不需要外部模型或向量数据库，适合作为本地
 * hybrid retrieval 的离线基线。它不是语义 Embedding；EmbeddingService 在配置远程服务后
 * 会使用真实向量，但旧片段仍可由本类兼容计算，RRF 和重排流程不需要重写。</p>
 */
public final class KnowledgeEmbedding {
    public static final int DIMENSION = 96;

    private KnowledgeEmbedding() {}

    public static double[] encode(String text) {
        double[] vector = new double[DIMENSION];
        List<String> terms = KnowledgeText.terms(text == null ? "" : text);
        for (String term : terms) {
            int hash = term.hashCode();
            int bucket = Math.floorMod(hash, DIMENSION);
            double weight = 1.0 + Math.min(3.0, term.length() / 4.0);
            vector[bucket] += (hash & 1) == 0 ? weight : -weight;
        }
        normalize(vector);
        return vector;
    }

    public static String serialize(double[] vector) {
        var result = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) result.append(',');
            result.append(String.format(java.util.Locale.ROOT, "%.8f", vector[i]));
        }
        return result.append(']').toString();
    }

    public static double[] parse(String json) {
        if (json == null || json.isBlank()) return new double[0];
        String body = json.trim();
        if (body.startsWith("[") && body.endsWith("]")) body = body.substring(1, body.length() - 1);
        String[] values = body.split(",");
        if (values.length == 0) return new double[0];
        double[] vector = new double[values.length];
        try {
            for (int i = 0; i < DIMENSION; i++) vector[i] = Double.parseDouble(values[i]);
            return vector;
        } catch (NumberFormatException ignored) {
            return new double[0];
        }
    }

    public static double cosine(double[] left, double[] right) {
        if (left.length != right.length) return 0;
        double dot = 0, leftNorm = 0, rightNorm = 0;
        for (int i = 0; i < left.length; i++) {
            dot += left[i] * right[i];
            leftNorm += left[i] * left[i];
            rightNorm += right[i] * right[i];
        }
        if (leftNorm == 0 || rightNorm == 0) return 0;
        return dot / Math.sqrt(leftNorm * rightNorm);
    }

    private static void normalize(double[] vector) {
        double norm = Math.sqrt(Arrays.stream(vector).map(value -> value * value).sum());
        if (norm == 0) return;
        for (int i = 0; i < vector.length; i++) vector[i] /= norm;
    }
}
