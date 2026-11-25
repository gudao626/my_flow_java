package com.myflow.utils;

import com.myflow.exception.BusinessException;

/** 内部调用也校验分页边界，避免绕过 Controller 后读取全部历史。 */
public final class PageUtils {
    private PageUtils() {}

    public static void check(int limit, int offset) {
        if (limit < 1 || limit > 50 || offset < 0) {
            throw new BusinessException(422, "分页参数超出范围。");
        }
    }
}
