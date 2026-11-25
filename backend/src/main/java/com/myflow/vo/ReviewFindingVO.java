package com.myflow.vo;

import lombok.Data;

/** 通过字段及引用校验后展示的问题，仍需要人工复核。 */
@Data
public class ReviewFindingVO {
    private String severity;

    private String filename;

    private String title;

    private String explanation;

    private String evidence;

    private String suggestion;
}
