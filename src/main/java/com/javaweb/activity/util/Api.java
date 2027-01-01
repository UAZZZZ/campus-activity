package com.javaweb.activity.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/** 接口层公共处理：请求体解析、参数读取、统一 JSON 响应。 */
public final class Api {

    public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private Api() {
    }

    public static JsonObject body(HttpServletRequest request) throws BizException {
        try {
            JsonElement element = JsonParser.parseReader(request.getReader());
            if (!element.isJsonObject()) {
                throw BizException.badRequest("请求体必须是 JSON 对象。");
            }
            return element.getAsJsonObject();
        } catch (IOException | IllegalStateException | com.google.gson.JsonSyntaxException e) {
            throw BizException.badRequest("请求体格式不正确。");
        }
    }

    public static String str(JsonObject body, String key) {
        if (body == null || !body.has(key) || body.get(key).isJsonNull()) {
            return "";
        }
        return body.get(key).getAsString().trim();
    }

    public static int intValue(JsonObject body, String key, int defaultValue) throws BizException {
        if (body == null || !body.has(key) || body.get(key).isJsonNull()) {
            return defaultValue;
        }
        try {
            return body.get(key).getAsInt();
        } catch (RuntimeException e) {
            throw BizException.badRequest("字段 " + key + " 必须是整数。");
        }
    }

    public static String param(HttpServletRequest request, String name) {
        String value = request.getParameter(name);
        return value == null ? "" : value.trim();
    }

    /** 取 @WebServlet("/api/xxx/*") 的通配部分作为动作名，与 contextPath 无关 */
    public static String action(HttpServletRequest request) {
        String info = request.getPathInfo();
        if (info == null || info.length() <= 1) {
            return "";
        }
        return info.substring(1).split("/")[0];
    }

    public static boolean boolValue(JsonObject body, String key) {
        return body != null && body.has(key) && !body.get(key).isJsonNull()
                && body.get(key).getAsBoolean();
    }

    public static void ok(HttpServletResponse response, Object data) throws IOException {
        write(response, 200, data);
    }

    public static void created(HttpServletResponse response, Object data) throws IOException {
        write(response, 201, data);
    }

    public static void error(HttpServletResponse response, int status, String message) throws IOException {
        JsonObject obj = new JsonObject();
        obj.addProperty("message", message);
        write(response, status, obj);
    }

    public static void write(HttpServletResponse response, int status, Object data) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.setCharacterEncoding("UTF-8");
        GSON.toJson(data, response.getWriter());
    }
}
