package com.myflow.agent;

import com.myflow.exception.BusinessException;
import com.myflow.service.IProjectMemoryService;
import com.myflow.utils.KnowledgeText;
import com.myflow.vo.ProjectMemoryVO;

import lombok.RequiredArgsConstructor;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** 在模型调用前，按本轮问题中的唯一仓库范围检索已批准记忆。 */
@Component
@RequiredArgsConstructor
public class MemoryContextAssembler {
    private static final Pattern REPO =
            Pattern.compile(
                    "https://github\\.com/([A-Za-z0-9-]+)/([A-Za-z0-9_.-]+)",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern GITHUB_URL =
            Pattern.compile("https://github\\.com/[A-Za-z0-9_./#?=&%-]+", Pattern.CASE_INSENSITIVE);
    private final IProjectMemoryService memories;

    public record Context(String status, String repoUrl, List<ProjectMemoryVO> hits) {}

    public Context assemble(String message) {
        var repos = new LinkedHashSet<String>();
        var matcher = REPO.matcher(message);
        while (matcher.find()) {
            String owner = matcher.group(1), repo = matcher.group(2);
            if (!repo.equals(".") && !repo.equals(".."))
                repos.add(("https://github.com/" + owner + "/" + repo).toLowerCase(Locale.ROOT));
        }
        if (repos.isEmpty()) return new Context("no_repo", null, List.of());
        // 同一问题出现多个仓库时不猜测范围，避免跨仓库记忆混入。
        if (repos.size() != 1) return new Context("ambiguous_repo", null, List.of());
        String repo = repos.iterator().next();
        String query = GITHUB_URL.matcher(message).replaceAll(" ").trim();
        if (query.isBlank()) return new Context("no_query", repo, List.of());
        if (query.length() > 200) query = query.substring(0, 200);
        if (KnowledgeText.terms(query).isEmpty()) return new Context("no_query", repo, List.of());
        try {
            var result = memories.search(repo, query, 3);
            return new Context(result.getStatus(), repo, new ArrayList<>(result.getHits()));
        } catch (BusinessException | DataAccessException e) {
            // 记忆属于辅助上下文，检索失败不丢弃用户本轮问题。
            return new Context("unavailable", repo, List.of());
        }
    }
}
