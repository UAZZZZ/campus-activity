package com.javaweb.activity.dao;

import com.javaweb.activity.model.Activity;
import com.javaweb.activity.model.Profile;
import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class ActivityDao {

    private ActivityDao() {
    }

    public static Activity findById(String id) throws SQLException {
        String sql = "SELECT * FROM activity WHERE id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /** 报名/递补路径：带行锁读取，保证同一活动上的名额判断串行化 */
    public static Activity findForUpdate(Connection c, String id) throws SQLException {
        String sql = "SELECT * FROM activity WHERE id=? FOR UPDATE";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    public static List<Activity> listPublished() throws SQLException {
        String sql = "SELECT * FROM activity WHERE status='PUBLISHED' ORDER BY start_time";
        List<Activity> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(map(rs));
            }
        }
        return list;
    }

    public static List<Activity> listByStatus(String status) throws SQLException {
        String sql = "SELECT * FROM activity WHERE status=? ORDER BY start_time";
        List<Activity> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, status);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(map(rs));
                }
            }
        }
        return list;
    }

    public static List<Activity> listByOrganizer(String organizerId) throws SQLException {
        String sql = "SELECT * FROM activity WHERE organizer_id=? ORDER BY start_time";
        List<Activity> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, organizerId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(map(rs));
                }
            }
        }
        return list;
    }

    public static Profile profileOf(String studentId) throws SQLException {
        Profile p = new Profile();
        p.studentId = studentId;
        String sql = "SELECT p.interests,p.free_slots,u.campus FROM student_profile p "
                + "JOIN sys_user u ON u.id=p.student_id WHERE p.student_id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, studentId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    p.interests = nvl(rs.getString("interests"));
                    p.freeSlots = nvl(rs.getString("free_slots"));
                    p.campus = nvl(rs.getString("campus"));
                }
            }
        }
        return p;
    }

    /** 乐观锁条件更新名额：只有版本匹配且未满时生效 */
    public static boolean takeSeat(Connection c, String id, int expectVersion) throws SQLException {
        String sql = "UPDATE activity SET enrolled=enrolled+1, version=version+1 "
                + "WHERE id=? AND version=? AND enrolled<capacity AND status='PUBLISHED'";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setInt(2, expectVersion);
            return ps.executeUpdate() > 0;
        }
    }

    /** 释放正式名额（取消报名时），无需版本条件，行锁保护下执行 */
    public static void releaseSeat(Connection c, String id) throws SQLException {
        String sql = "UPDATE activity SET enrolled=GREATEST(enrolled-1,0), version=version+1 WHERE id=?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.executeUpdate();
        }
    }

    public static boolean setStatus(String id, String status) throws SQLException {
        String sql = "UPDATE activity SET status=? WHERE id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setString(2, id);
            return ps.executeUpdate() > 0;
        }
    }

    public static boolean create(String id, String organizerId, String title, String category,
                                 String campus, String location, String description,
                                 String start, String end, String deadline, int capacity,
                                 String eligibilityCampus, String eligibilityTag) throws SQLException {
        String sql = "INSERT INTO activity(id,organizer_id,title,category,campus,location,description,"
                + "start_time,end_time,reg_deadline,capacity,eligibility_campus,eligibility_tag,status) "
                + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,'PENDING')";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setString(2, organizerId);
            ps.setString(3, title);
            ps.setString(4, category);
            ps.setString(5, campus);
            ps.setString(6, location);
            ps.setString(7, description);
            ps.setString(8, start);
            ps.setString(9, end);
            ps.setString(10, deadline);
            ps.setInt(11, capacity);
            ps.setString(12, eligibilityCampus);
            ps.setString(13, eligibilityTag);
            return ps.executeUpdate() > 0;
        }
    }

    public static void adjustWaiting(Connection c, String id, int delta) throws SQLException {
        String sql = "UPDATE activity SET waiting=GREATEST(waiting+?,0) WHERE id=?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, delta);
            ps.setString(2, id);
            ps.executeUpdate();
        }
    }

    private static Activity map(ResultSet rs) throws SQLException {
        Activity a = new Activity();
        a.id = rs.getString("id");
        a.organizerId = rs.getString("organizer_id");
        a.title = rs.getString("title");
        a.category = rs.getString("category");
        a.campus = rs.getString("campus");
        a.location = rs.getString("location");
        a.description = nvl(rs.getString("description"));
        a.eligibilityCampus = nvl(rs.getString("eligibility_campus"));
        a.eligibilityTag = nvl(rs.getString("eligibility_tag"));
        a.startTime = rs.getString("start_time");
        a.endTime = rs.getString("end_time");
        a.regDeadline = rs.getString("reg_deadline");
        a.capacity = rs.getInt("capacity");
        a.enrolled = rs.getInt("enrolled");
        a.waiting = rs.getInt("waiting");
        a.status = rs.getString("status");
        a.version = rs.getInt("version");
        return a;
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}
