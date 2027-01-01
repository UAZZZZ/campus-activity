package com.javaweb.activity.servlet;

import com.javaweb.activity.dao.NotificationDao;
import com.javaweb.activity.filter.AuthFilter;
import com.javaweb.activity.model.User;
import com.javaweb.activity.util.Api;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 站内通知：所有已登录角色共用，只看自己的通知。 */
@WebServlet("/api/notifications/*")
public class NotificationServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("unread", NotificationDao.unreadCount(me.id));
            data.put("items", NotificationDao.listByUser(me.id, 30));
            Api.ok(response, data);
        } catch (SQLException e) {
            Api.error(response, 500, "查询失败，请稍后重试。");
        }
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        String action = Api.action(request);
        if ("read".equals(action)) {
            try {
                NotificationDao.markAllRead(me.id);
                Api.ok(response, "已全部标记为已读。");
            } catch (SQLException e) {
                Api.error(response, 500, "操作失败，请稍后重试。");
            }
            return;
        }
        Api.error(response, 404, "接口不存在。");
    }
}
