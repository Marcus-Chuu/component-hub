package com.company.componenthub.common.error;

/**
 * description : 可预期业务异常，携带稳定业务错误码供统一异常处理器转换
 */
public class BusinessException extends RuntimeException {
    /**
     * 业务错误码
     */
    private final String code;

    /**
     * description : 创建业务异常
     *
     * @param code 业务错误码
     * @param message 用户提示
     */
    public BusinessException(String code, String message) {
        super(message);
        this.code = code;
    }

    /**
     * description : 返回业务错误码
     *
     * @return 业务错误码
     */
    public String code() {
        return code;
    }
}
