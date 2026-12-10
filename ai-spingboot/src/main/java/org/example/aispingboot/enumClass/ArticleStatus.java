package org.example.aispingboot.enumClass;

import lombok.Getter;

@Getter
public enum ArticleStatus {
    DRAFT(0, "草稿"),
    PUBLISHED(1, "已发布"),
    OFFLINE(2, "已下线");

    private final Integer code;
    private final String description;

    ArticleStatus(Integer code, String description) {
        this.code = code;
        this.description = description;
    }

    public static boolean isValid(Integer code) {
        if (code == null) {
            return false;
        }
        for (ArticleStatus status : values()) {
            if (status.code.equals(code)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isManageable(Integer code) {
        return PUBLISHED.code.equals(code) || OFFLINE.code.equals(code);
    }
}
