package com.javaweb.activity.filter;

import com.javaweb.activity.dao.TokenDao;
import com.javaweb.activity.dao.UserDao;
import com.javaweb.activity.model.User;
import com.javaweb.activity.util.Api;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.annotation.WebFilter;
import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.IOException;
import java.sql.SQLException;

/**
 * 统一权限过滤器，映射 /api/*。
 * 先校验登录态与启用状态，再按路径前缀校验角色；
 * 数据归属（主办方只能看自己的活动、学生只能看自己报名）由服务层另行判断。
 */
@WebFilter(urlPatterns = "/api/*")
public class AuthFilter implements Filter {

    public static final String SESSION_USER = "loginUser";
    public static final String ATTR_OPERATOR = "opLog.operator";
    public static final String ATTR_ROLE = "opLog.role";
    public static final String ATTR_STATUS = "opLog.status";
    public static final String ATTR_START = "opLog.start";

    @Override
    public void init(FilterConfig filterConfig) {
    }

    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse,
                         FilterChain chain) throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) servletRequest;
        HttpServletResponse response = (HttpServletResponse) servletResponse;
        request.setCharacterEncoding("UTF-8");
        request.setAttribute(ATTR_START, System.currentTimeMillis());

        String path = path(request);
        boolean loginRequest = "/api/sessions".equals(path) && "POST".equals(request.getMethod());

        try {
            if (loginRequest || "OPTIONS".equals(request.getMethod())) {
                chain.doFilter(request, response);
                return;
            }

            User user;
            try {
                user = currentUser(request);
            } catch (SQLException e) {
                Api.error(response, 500, "数据库访问失败，请稍后重试。");
                return;
            }
            if (user == null) {
                Api.error(response, 401, "请先登录后再操作。");
                return;
            }
            if (!user.enabled) {
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                Api.error(response, 401, "账号已被禁用，请联系管理员。");
                return;
            }

            request.setAttribute(ATTR_OPERATOR, user.id);
            request.setAttribute(ATTR_ROLE, user.role);

            String requiredRole = requiredRole(path);
            if (requiredRole != null && !requiredRole.equals(user.role)) {
                Api.error(response, 403, "当前账号无权访问该功能，仅" + roleName(requiredRole) + "可使用。");
                return;
            }

            // 先推进活动/递补名额的生命周期（过期活动置 ENDED、超时未确认名额顺延），再处理业务
            com.javaweb.activity.service.LifecycleService.tick();

            chain.doFilter(request, response);
        } finally {
            request.setAttribute(ATTR_STATUS, response.getStatus());
            com.javaweb.activity.listener.OperationLogListener.record(request);
        }
    }

    @Override
    public void destroy() {
    }

    private User currentUser(HttpServletRequest request) throws SQLException {
        HttpSession session = request.getSession(false);
        if (session != null) {
            Object value = session.getAttribute(SESSION_USER);
            if (value instanceof User) {
                return (User) value;
            }
        }
        String token = readToken(request);
        if (token == null) {
            return null;
        }
        String userId = TokenDao.resolve(token);
        if (userId == null) {
            return null;
        }
        User user = UserDao.findById(userId);
        if (user == null || !user.enabled) {
            return null;
        }
        request.getSession(true).setAttribute(SESSION_USER, user);
        return user;
    }

    private String readToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (TokenDao.COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String ctx = request.getContextPath();
        return (ctx == null || ctx.isEmpty()) ? uri : uri.substring(ctx.length());
    }

    private String requiredRole(String path) {
        if (path.startsWith("/api/admin/")) {
            return User.ADMIN;
        }
        if (path.startsWith("/api/organizer/")) {
            return User.ORGANIZER;
        }
        if (path.startsWith("/api/student/")) {
            return User.STUDENT;
        }
        return null;
    }

    private String roleName(String role) {
        switch (role) {
            case User.ADMIN: return "校区管理员";
            case User.ORGANIZER: return "活动主办方";
            case User.STUDENT: return "学生";
            default: return "登录用户";
        }
    }
}
