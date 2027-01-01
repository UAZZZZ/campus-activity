package com.javaweb.activity.listener;

import com.javaweb.activity.dao.LogDao;
import com.javaweb.activity.filter.AuthFilter;

import javax.servlet.ServletContextEvent;
import javax.servlet.ServletContextListener;
import javax.servlet.annotation.WebListener;
import javax.servlet.http.HttpServletRequest;

/**
 * 操作日志监听器：请求完成时统一落库，业务 Servlet 无需重复写日志代码。
 * 通过 request attribute 从过滤器取操作人、角色和响应状态。
 */
@WebListener
public class OperationLogListener implements ServletContextListener {

    @Override
    public void contextInitialized(ServletContextEvent event) {
        // 声明式监听器，初始化无需额外动作
    }

    @Override
    public void contextDestroyed(ServletContextEvent event) {
    }

    /** 供过滤器/工具调用：把一次请求的信息写入日志 */
    public static void record(HttpServletRequest request) {
        Object start = request.getAttribute(AuthFilter.ATTR_START);
        long cost = 0;
        if (start instanceof Long) {
            cost = System.currentTimeMillis() - (Long) start;
        }
        Object status = request.getAttribute(AuthFilter.ATTR_STATUS);
        int code = status instanceof Integer ? (Integer) status : 0;
        String operator = str(request, AuthFilter.ATTR_OPERATOR);
        String role = str(request, AuthFilter.ATTR_ROLE);
        String method = request.getMethod();
        String path = request.getRequestURI();
        String ip = request.getRemoteAddr();
        LogDao.write(operator, role, method, path, ip, code, cost);
    }

    private static String str(HttpServletRequest request, String key) {
        Object value = request.getAttribute(key);
        return value == null ? "" : value.toString();
    }
}
