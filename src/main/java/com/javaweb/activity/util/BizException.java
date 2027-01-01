package com.javaweb.activity.util;

/** 业务异常：携带状态码与面向用户的提示。 */
public class BizException extends Exception {

    private final int status;

    public BizException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }

    public static BizException badRequest(String message) {
        return new BizException(400, message);
    }

    public static BizException unauthorized(String message) {
        return new BizException(401, message);
    }

    public static BizException forbidden(String message) {
        return new BizException(403, message);
    }

    public static BizException notFound(String message) {
        return new BizException(404, message);
    }

    /** 状态冲突：重复报名、超额、报名期结束 → 409 */
    public static BizException conflict(String message) {
        return new BizException(409, message);
    }
}
