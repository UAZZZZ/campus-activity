package com.javaweb.activity.service;

import com.javaweb.activity.dao.AnnouncementDao;
import com.javaweb.activity.dao.NotificationDao;
import com.javaweb.activity.dao.UserDao;
import com.javaweb.activity.model.User;
import com.javaweb.activity.util.BizException;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 公告服务：管理员发布公告，并推送到目标用户的站内通知。
 * 发布与通知推送在同一业务动作内完成——公告栏展示历史，通知铃铛负责提醒。
 */
public final class AnnouncementService {

    private static final int TITLE_MAX = 60;
    private static final int CONTENT_MAX = 1000;

    private AnnouncementService() {
    }

    public static Map<String, Object> publish(String title, String content, String campus, String adminId)
            throws SQLException, BizException {
        if (title == null || title.isEmpty()) {
            throw BizException.badRequest("请填写公告标题。");
        }
        if (content == null || content.isEmpty()) {
            throw BizException.badRequest("请填写公告内容。");
        }
        if (title.length() > TITLE_MAX) {
            throw BizException.badRequest("公告标题不超过 " + TITLE_MAX + " 字。");
        }
        if (content.length() > CONTENT_MAX) {
            throw BizException.badRequest("公告内容不超过 " + CONTENT_MAX + " 字。");
        }
        String target = campus == null ? "" : campus.trim();
        if (!target.isEmpty() && !"中心校区".equals(target)
                && !"南校区".equals(target) && !"北校区".equals(target)) {
            throw BizException.badRequest("公告目标校区无效。");
        }

        int id = AnnouncementDao.publish(title, content, target, adminId);

        // 站内通知：目标校区（或全校）的启用账号，不含管理员本人
        List<String> targets = new ArrayList<>();
        for (User u : UserDao.listEnabled()) {
            if (User.ADMIN.equals(u.role) || u.id.equals(adminId)) {
                continue;
            }
            if (!target.isEmpty() && !target.equals(u.campus)) {
                continue;
            }
            targets.add(u.id);
        }
        if (!targets.isEmpty()) {
            String brief = content.length() > 440 ? content.substring(0, 440) + "……" : content;
            NotificationDao.notifyUsers(targets, "公告：" + title,
                    brief + " 完整内容请查看页面顶部「校园公告」。");
        }
        return AnnouncementDao.findById(id);
    }
}
