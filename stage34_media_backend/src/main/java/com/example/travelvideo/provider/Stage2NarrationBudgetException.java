package com.example.travelvideo.provider;

import java.util.List;

/** 阶段二可调整的旁白预算错误；保留逐镜头信息供前端展示。 */
public class Stage2NarrationBudgetException extends IllegalArgumentException {
    private final List<?> issues;

    public Stage2NarrationBudgetException(String message, List<?> issues, Throwable cause) {
        super(message, cause);
        this.issues = List.copyOf(issues);
    }

    public List<?> getIssues() { return issues; }
}
