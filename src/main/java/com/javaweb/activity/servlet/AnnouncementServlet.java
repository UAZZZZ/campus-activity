package com.javaweb.activity.servlet;

import com.javaweb.activity.dao.AnnouncementDao;
import com.javaweb.activity.filter.AuthFilter;
import com.javaweb.activity.model.User;
import com.javaweb.activity.util.Api;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.SQLException;

/** 校园公告：所有已登录角色可读，按所属校区过滤（全校公告 + 本校区公告）。 */
@WebServlet("/api/announcements")
public class AnnouncementServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        try {
            Api.ok(response, AnnouncementDao.listForCampus(me.campus, 20));
        } catch (SQLException e) {
            Api.error(response, 500, "查询失败，请稍后重试。");
        }
    }
}
