package com.myflow.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/** 保留 limit/offset 协议，总数与当前页数据一起返回。 */
@Data
@AllArgsConstructor
public class PageVO<T> {
    private long total;
    private int limit;
    private int offset;
    private List<T> items;
}
