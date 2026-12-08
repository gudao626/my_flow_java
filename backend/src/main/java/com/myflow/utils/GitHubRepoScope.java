package com.myflow.utils;

import com.myflow.exception.BusinessException;

import java.util.Locale;
import java.util.regex.Pattern;

/** 统一仓库隔离键；空字符串专门表示手工导入的未归属资料。 */
public final class GitHubRepoScope {
    private static final Pattern REPO = Pattern.compile(
            "^https://github\\.com/([A-Za-z0-9-]+)/([A-Za-z0-9_.-]+?)/?$",
            Pattern.CASE_INSENSITIVE);

    private GitHubRepoScope() {}

    public static String optional(String value) {
        if (value == null || value.isBlank()) return "";
        var match = REPO.matcher(value.strip());
        if (!match.matches() || match.group(2).equals(".") || match.group(2).equals(".."))
            throw new BusinessException(422, "请填写 GitHub 仓库主页链接，例如 https://github.com/owner/repo。");
        return ("https://github.com/" + match.group(1) + "/" + match.group(2))
                .toLowerCase(Locale.ROOT);
    }
}
