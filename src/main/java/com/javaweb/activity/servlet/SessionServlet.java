package com.javaweb.activity.servlet;

import com.javaweb.activity.dao.TokenDao;
import com.javaweb.activity.dao.UserDao;
import com.javaweb.activity.filter.AuthFilter;
import com.javaweb.activity.model.User;
import com.javaweb.activity.util.Api;
import com.javaweb.activity.util.BizException;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.IOException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 会话接口：登录、退出、当前用户。 */
@WebServlet("/api/sessions")
public class SessionServlet extends HttpServlet {

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        try {
            com.google.gson.JsonObject body = Api.body(request);
            String id = Api.str(body, "id");
            String password = Api.str(body, "password");
            User user = UserDao.findForLogin(id, password);
            if (user == null) {
                Api.error(response, 401, "账号或密码不正确。");
                return;
            }
            if (!user.enabled) {
                Api.error(response, 401, "账号已被禁用。");
                return;
            }
            String token = TokenDao.issue(user.id);
            Cookie cookie = new Cookie(TokenDao.COOKIE_NAME, token);
            cookie.setPath("/");
            cookie.setHttpOnly(true);
            response.addCookie(cookie);
            HttpSession session = request.getSession(true);
            session.setAttribute(AuthFilter.SESSION_USER, user);
            Api.ok(response, view(user));
        } catch (SQLException e) {
            Api.error(response, 500, "登录失败，请稍后重试。");
        } catch (BizException e) {
            Api.error(response, e.getStatus(), e.getMessage());
        }
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        Object value = request.getSession(false) == null ? null
                : request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        if (!(value instanceof User)) {
            Api.error(response, 401, "尚未登录。");
            return;
        }
        Api.ok(response, view((User) value));
    }

    @Override
    protected void doDelete(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (TokenDao.COOKIE_NAME.equals(cookie.getName())) {
                    try {
                        TokenDao.revoke(cookie.getValue());
                    } catch (SQLException ignored) {
                    }
                    cookie.setValue("");
                    cookie.setMaxAge(0);
                    cookie.setPath("/");
                    response.addCookie(cookie);
                }
            }
        }
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        Api.ok(response, "已退出。");
    }

    private Map<String, Object> view(User user) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", user.id);
        m.put("name", user.name);
        m.put("role", user.role);
        m.put("roleLabel", user.roleLabel());
        m.put("campus", user.campus);
        return m;
    }
}
