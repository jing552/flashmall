package com.flashmall.common.exception;

public enum ErrorCode {

    BAD_REQUEST(40000, 400, "请求参数错误"),
    UNAUTHORIZED(40100, 401, "未登录或登录已过期"),
    FORBIDDEN(40300, 403, "无权限执行该操作"),
    NOT_FOUND(40400, 404, "资源不存在"),
    CONFLICT(40900, 409, "资源状态冲突"),
    TOO_MANY_REQUESTS(42900, 429, "请求过于频繁，请稍后重试"),
    INTERNAL_ERROR(50000, 500, "服务器内部错误"),
    SERVICE_UNAVAILABLE(50300, 503, "服务繁忙，请稍后重试");

    private final int code;
    private final int httpStatus;
    private final String message;

    ErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getMessage() {
        return message;
    }
}
