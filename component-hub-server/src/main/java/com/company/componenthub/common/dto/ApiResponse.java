package com.company.componenthub.common.dto;

import org.slf4j.MDC;

/**
 * description : 统一 API 响应结构
 *
 * @param code 业务码
 * @param message 提示信息
 * @param data 响应数据
 * @param traceId 链路标识
 */
public record ApiResponse<T>(String code, String message, T data, String traceId) {

    /**
     * description : 构造带数据的成功响应
     *
     * @param data 响应数据
     * @return 成功响应
     */
    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>("OK", "success", data, currentTraceId());
    }

    /**
     * description : 构造无数据的成功响应
     *
     * @return 成功响应
     */
    public static ApiResponse<Void> success() {
        return success(null);
    }

    /**
     * description : 构造失败响应
     *
     * @param code 错误码
     * @param message 错误信息
     * @return 失败响应
     */
    public static <T> ApiResponse<T> failure(String code, String message) {
        return new ApiResponse<>(code, message, null, currentTraceId());
    }

    /**
     * description : 读取当前请求 TraceId
     *
     * @return TraceId
     */
    private static String currentTraceId() {
        String traceId = MDC.get("traceId");
        return traceId == null ? "" : traceId;
    }
}
