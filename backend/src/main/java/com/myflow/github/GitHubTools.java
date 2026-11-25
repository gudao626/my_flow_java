package com.myflow.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.myflow.common.*;
import com.myflow.exception.BusinessException;

import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class GitHubTools {
    public static final int MAX_FILES = 20, MAX_PATCH_CHARS = 4000;
    private static final Pattern PATH =
            Pattern.compile("/([a-zA-Z0-9-]+)/([a-zA-Z0-9_.-]+)/pull/([1-9][0-9]{0,18})/?");
    private static final Pattern SHA = Pattern.compile("[a-fA-F0-9]{40}");

    public record Pr(String owner, String repo, String number) {
        public String repoPath() {
            return "/repos/" + owner + "/" + repo;
        }

        public String path() {
            return repoPath() + "/pulls/" + number;
        }

        public String url() {
            return "https://github.com/" + owner + "/" + repo + "/pull/" + number;
        }
    }

    private final GitHubClient client;

    public GitHubTools(GitHubClient client) {
        this.client = client;
    }

    public static Pr parsePr(String value) {
        try {
            URI url = URI.create(value.trim());
            var match = PATH.matcher(url.getRawPath());
            if (!"https".equals(url.getScheme())
                    || !"github.com".equalsIgnoreCase(url.getRawAuthority())
                    || !match.matches()
                    || Set.of(".", "..").contains(match.group(2)))
                throw new IllegalArgumentException();
            return new Pr(match.group(1), match.group(2), match.group(3));
        } catch (Exception e) {
            throw new BusinessException(422, "Expected https://github.com/owner/repo/pull/123");
        }
    }

    private static String sha(JsonNode pr, String side) {
        String value = pr.path(side).path("sha").asText();
        if (!SHA.matcher(value).matches())
            throw new BusinessException(502, "GitHub returned invalid SHA");
        return value;
    }

    private ObjectNode unavailable(BusinessException e) {
        return Jsons.error(e.getMessage())
                .put("status", "unavailable")
                .put("http_status", e.getStatus());
    }

    public ObjectNode getPr(String url) {
        Pr pr = parsePr(url);
        try {
            JsonNode data = client.get(pr.path()).body();
            String head = sha(data, "head");
            ObjectNode checks = checks(pr, head);
            ObjectNode result = metadata(data).put("head_sha", head).put("source_url", pr.url());
            result.set("check_runs", checks);
            result.put("ci_assessment", assess(checks));
            return result;
        } catch (BusinessException e) {
            return unavailable(e);
        }
    }

    public ObjectNode getFiles(String url) {
        Pr pr = parsePr(url);
        try {
            ObjectNode result = files(pr);
            return result.put("source_url", pr.url() + "/files")
                    .put("snapshot", "live_pr_diff_not_pinned_to_sha");
        } catch (BusinessException e) {
            return unavailable(e);
        }
    }

    public ObjectNode reviewContext(String url) {
        Pr pr = parsePr(url);
        try {
            JsonNode before = client.get(pr.path()).body();
            String head = sha(before, "head"), base = sha(before, "base");
            ObjectNode files = files(pr), checks = checks(pr, head);
            JsonNode after = client.get(pr.path()).body();
            String afterHead = sha(after, "head"), afterBase = sha(after, "base");
            if (!head.equals(afterHead) || !base.equals(afterBase)) {
                // 变化时丢弃整组代码与 CI，不能让模型继续使用可能混用版本的证据。
                ObjectNode stale =
                        Jsons.obj()
                                .put("status", "stale")
                                .put("source_url", pr.url())
                                .put(
                                        "reason",
                                        "PR head or base changed during lookup. Query again.");
                stale.set("before", Jsons.obj().put("head_sha", head).put("base_sha", base));
                stale.set(
                        "after", Jsons.obj().put("head_sha", afterHead).put("base_sha", afterBase));
                return stale;
            }
            ObjectNode result =
                    metadata(before)
                            .put("status", "ready")
                            .put("source_url", pr.url())
                            .put("head_sha", head)
                            .put("base_sha", base)
                            .put("version_check", "unchanged_at_observation_boundaries")
                            .put("snapshot_guarantee", "best_effort_not_atomic")
                            .put("ci_assessment", assess(checks));
            result.set("files", files);
            result.set("check_runs", checks);
            return result;
        } catch (BusinessException e) {
            return unavailable(e).put("source_url", pr.url());
        }
    }

    private static ObjectNode metadata(JsonNode data) {
        if (!data.path("title").isTextual()
                || !data.path("state").isTextual()
                || !data.path("merged").isBoolean())
            throw new BusinessException(502, "Invalid PR metadata");
        return Jsons.obj()
                .put("title", data.path("title").asText())
                .put("state", data.path("state").asText())
                .put("merged", data.path("merged").asBoolean());
    }

    private ObjectNode files(Pr pr) {
        var response = client.get(pr.path() + "/files?per_page=" + MAX_FILES);
        return summarizeFiles(response.body(), response.hasNext());
    }

    public static ObjectNode summarizeFiles(JsonNode rows, boolean next) {
        if (!rows.isArray()) throw new BusinessException(502, "Invalid files response");
        ArrayNode items = Jsons.arr();
        for (int i = 0; i < Math.min(rows.size(), MAX_FILES); i++) {
            JsonNode row = rows.get(i);
            if (!row.path("filename").isTextual())
                throw new BusinessException(502, "Invalid file record");
            ObjectNode item = Jsons.obj();
            for (String key :
                    List.of("filename", "previous_filename", "status", "additions", "deletions"))
                item.set(key, row.path(key).isMissingNode() ? NullNode.instance : row.path(key));
            boolean provided = row.path("patch").isTextual();
            String patch = row.path("patch").asText("");
            item.set(
                    "patch",
                    provided
                            ? TextNode.valueOf(
                                    patch.substring(0, Math.min(patch.length(), MAX_PATCH_CHARS)))
                            : NullNode.instance);
            item.put(
                    "patch_status",
                    !provided
                            ? "unavailable"
                            : patch.length() > MAX_PATCH_CHARS ? "truncated" : "provided");
            items.add(item);
        }
        ObjectNode result =
                Jsons.obj()
                        .put(
                                "status",
                                next || rows.size() > MAX_FILES
                                        ? "incomplete"
                                        : items.isEmpty() ? "empty" : "available")
                        .put("returned_files", items.size());
        result.set("items", items);
        return result;
    }

    private ObjectNode checks(Pr pr, String head) {
        try {
            var response =
                    client.get(pr.repoPath() + "/commits/" + head + "/check-runs?per_page=30");
            JsonNode data = response.body(), rows = data.path("check_runs");
            if (!rows.isArray()
                    || !data.path("total_count").isIntegralNumber()
                    || data.path("total_count").asInt() < rows.size())
                throw new BusinessException(502, "Invalid check runs response");
            ArrayNode items = Jsons.arr();
            for (JsonNode row : rows) {
                if (!head.equals(row.path("head_sha").asText())) continue;
                ObjectNode item = Jsons.obj();
                for (String key :
                        List.of("name", "status", "conclusion", "html_url", "details_url"))
                    item.set(
                            key, row.path(key).isMissingNode() ? NullNode.instance : row.path(key));
                items.add(item);
            }
            boolean incomplete =
                    response.hasNext()
                            || data.path("total_count").asInt() > rows.size()
                            || items.size() != rows.size();
            ObjectNode result =
                    Jsons.obj()
                            .put(
                                    "status",
                                    incomplete
                                            ? "incomplete"
                                            : items.isEmpty() ? "empty" : "available");
            result.set("items", items);
            return result;
        } catch (BusinessException e) {
            return unavailable(e);
        }
    }

    public static String assess(JsonNode checks) {
        JsonNode items = checks.path("items");
        boolean pending = false, allSuccess = items.isArray() && !items.isEmpty();
        for (JsonNode item : items) {
            String status = item.path("status").asText(),
                    conclusion = item.path("conclusion").asText();
            if ("completed".equals(status)
                    && Set.of("failure", "timed_out", "startup_failure").contains(conclusion))
                return "failed";
            pending |=
                    Set.of("queued", "in_progress", "requested", "waiting", "pending")
                            .contains(status);
            allSuccess &= "completed".equals(status) && "success".equals(conclusion);
        }
        if (pending) return "pending";
        return "available".equals(checks.path("status").asText()) && allSuccess
                ? "observed_success"
                : "insufficient_evidence";
    }
}
