package com.javaweb.activity.dao;

import com.javaweb.activity.model.Enrollment;
import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public final class EnrollmentDao {

    /** 候补转正（OFFERED）后的确认期限（分钟） */
    public static final int OFFER_TTL_MINUTES = 30;

    private EnrollmentDao() {
    }

    public static Enrollment findOne(String activityId, String studentId) throws SQLException {
        String sql = "SELECT * FROM enrollment WHERE activity_id=? AND student_id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, activityId);
            ps.setString(2, studentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    public static Enrollment findOne(Connection c, String activityId, String studentId) throws SQLException {
        String sql = "SELECT * FROM enrollment WHERE activity_id=? AND student_id=?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, activityId);
            ps.setString(2, studentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /** 插入报名记录；唯一键冲突返回 false，由调用方转成重复报名提示 */
    public static boolean insert(Connection c, String activityId, String studentId,
                                 String state, int queueNo) throws SQLException {
        String sql = "INSERT INTO enrollment(activity_id,student_id,state,queue_no) VALUES(?,?,?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, activityId);
            ps.setString(2, studentId);
            ps.setString(3, state);
            ps.setInt(4, queueNo);
            return ps.executeUpdate() > 0;
        }
    }

    /** 更新状态。CAS：仅当记录仍处于 expect 状态时生效，避免重复取消/重复递补 */
    public static boolean transition(Connection c, String activityId, String studentId,
                                     String expect, String next, String skipReason) throws SQLException {
        String sql = "UPDATE enrollment SET state=?, skip_reason=?, offer_deadline=NULL, updated_at=? "
                + "WHERE activity_id=? AND student_id=? AND state=?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, next);
            ps.setString(2, skipReason == null ? "" : skipReason);
            ps.setTimestamp(3, Timestamp.valueOf(LocalDateTime.now()));
            ps.setString(4, activityId);
            ps.setString(5, studentId);
            ps.setString(6, expect);
            return ps.executeUpdate() > 0;
        }
    }

    /** 候补递补发放名额：WAITLISTED → OFFERED，并写入确认截止时间（默认 30 分钟） */
    public static boolean offer(Connection c, String activityId, String studentId) throws SQLException {
        String sql = "UPDATE enrollment SET state='OFFERED', skip_reason='', "
                + "offer_deadline=DATE_ADD(NOW(), INTERVAL ? MINUTE), updated_at=NOW(3) "
                + "WHERE activity_id=? AND student_id=? AND state='WAITLISTED'";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, OFFER_TTL_MINUTES);
            ps.setString(2, activityId);
            ps.setString(3, studentId);
            return ps.executeUpdate() > 0;
        }
    }

    /** 学生确认名额：仅当处于 OFFERED 且未过期时 OFFERED → ENROLLED */
    public static boolean confirm(Connection c, String activityId, String studentId) throws SQLException {
        String sql = "UPDATE enrollment SET state='ENROLLED', offer_deadline=NULL, skip_reason='', updated_at=NOW(3) "
                + "WHERE activity_id=? AND student_id=? AND state='OFFERED' AND offer_deadline >= NOW()";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, activityId);
            ps.setString(2, studentId);
            return ps.executeUpdate() > 0;
        }
    }

    /** 递补确认超时：OFFERED → EXPIRED（CAS 仅在仍为 OFFERED 且确实过期时生效） */
    public static boolean expireOffer(Connection c, String activityId, String studentId) throws SQLException {
        String sql = "UPDATE enrollment SET state='EXPIRED', skip_reason='超过确认时限未确认，名额已顺延', updated_at=NOW(3) "
                + "WHERE activity_id=? AND student_id=? AND state='OFFERED' AND offer_deadline < NOW()";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, activityId);
            ps.setString(2, studentId);
            return ps.executeUpdate() > 0;
        }
    }

    /** 重新进入候补：取消/跳过/超时后再次报名候补时重置候补序号 */
    public static boolean reWaitlist(Connection c, String activityId, String studentId,
                                     String expectState, int queueNo) throws SQLException {
        String sql = "UPDATE enrollment SET state='WAITLISTED', queue_no=?, skip_reason='', "
                + "offer_deadline=NULL, updated_at=NOW(3) WHERE activity_id=? AND student_id=? AND state=?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, queueNo);
            ps.setString(2, activityId);
            ps.setString(3, studentId);
            ps.setString(4, expectState);
            return ps.executeUpdate() > 0;
        }
    }

    /** 候补队列：按序号升序，逐个复核资格 */
    public static List<Enrollment> waitlist(Connection c, String activityId) throws SQLException {
        String sql = "SELECT * FROM enrollment WHERE activity_id=? AND state='WAITLISTED' ORDER BY queue_no ASC";
        List<Enrollment> list = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, activityId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(map(rs));
                }
            }
        }
        return list;
    }

    /** 已过期仍未确认的候补名额记录（由 LifecycleService 惰性清理并顺延） */
    public static List<Enrollment> expiredOffers() throws SQLException {
        String sql = "SELECT * FROM enrollment WHERE state='OFFERED' AND offer_deadline < NOW()";
        List<Enrollment> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(map(rs));
            }
        }
        return list;
    }

    /** 学生已报名且未取消的活动，用于时间冲突检测 */
    public static List<String> enrolledActivityIds(Connection c, String studentId) throws SQLException {
        String sql = "SELECT activity_id FROM enrollment WHERE student_id=? AND state='ENROLLED'";
        List<String> ids = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, studentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
            }
        }
        return ids;
    }

    /** 学生当前持有的、尚未开始的正式名额数（含待确认 offer），用于"同时最多 3 个名额"限制 */
    public static int activeSeatCount(Connection c, String studentId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM enrollment e JOIN activity a ON a.id=e.activity_id "
                + "WHERE e.student_id=? AND e.state IN ('ENROLLED','OFFERED') AND a.start_time > NOW()";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, studentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static List<Enrollment> listByStudent(String studentId) throws SQLException {
        String sql = "SELECT e.*, a.title AS activity_title, a.start_time, a.end_time, a.campus, "
                + "a.checkin_open AS checkin_open "
                + "FROM enrollment e JOIN activity a ON a.id=e.activity_id "
                + "WHERE e.student_id=? AND e.state<>'CANCELLED' ORDER BY a.start_time";
        List<Enrollment> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, studentId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Enrollment e = map(rs);
                    e.activityTitle = rs.getString("activity_title");
                    e.startTime = rs.getString("start_time");
                    e.endTime = rs.getString("end_time");
                    e.campus = rs.getString("campus");
                    e.checkinOpen = rs.getInt("checkin_open") == 1;
                    list.add(e);
                }
            }
        }
        return list;
    }

    public static List<Enrollment> listByActivity(String activityId) throws SQLException {
        String sql = "SELECT e.*, a.title AS activity_title, u.name AS student_name, u.campus AS student_campus "
                + "FROM enrollment e JOIN activity a ON a.id=e.activity_id "
                + "LEFT JOIN sys_user u ON u.id=e.student_id WHERE e.activity_id=? "
                + "ORDER BY FIELD(e.state,'ENROLLED','OFFERED','WAITLISTED','SKIPPED','EXPIRED','CANCELLED'), e.queue_no";
        List<Enrollment> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, activityId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Enrollment e = map(rs);
                    e.activityTitle = rs.getString("activity_title");
                    e.studentName = rs.getString("student_name");
                    e.campus = rs.getString("student_campus");
                    list.add(e);
                }
            }
        }
        return list;
    }

    public static int nextQueueNo(Connection c, String activityId) throws SQLException {
        String sql = "SELECT COALESCE(MAX(queue_no),0)+1 FROM enrollment WHERE activity_id=? AND state='WAITLISTED'";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, activityId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 1;
            }
        }
    }

    /** 现场签到：仅已报名且未签到者可签 */
    public static boolean checkin(Connection c, String activityId, String studentId) throws SQLException {
        String sql = "UPDATE enrollment SET attended=1, checkin_at=NOW(), updated_at=NOW(3) "
                + "WHERE activity_id=? AND student_id=? AND state='ENROLLED' AND attended=0";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, activityId);
            ps.setString(2, studentId);
            return ps.executeUpdate() > 0;
        }
    }

    public static boolean checkin(String activityId, String studentId) throws SQLException {
        try (Connection c = DbUtil.getConnection()) {
            return checkin(c, activityId, studentId);
        }
    }

    private static Enrollment map(ResultSet rs) throws SQLException {
        Enrollment e = new Enrollment();
        e.id = rs.getInt("id");
        e.activityId = rs.getString("activity_id");
        e.studentId = rs.getString("student_id");
        e.state = rs.getString("state");
        e.queueNo = rs.getInt("queue_no");
        e.skipReason = rs.getString("skip_reason");
        e.offerDeadline = rs.getString("offer_deadline");
        e.attended = rs.getInt("attended") == 1;
        e.checkinAt = rs.getString("checkin_at");
        e.createdAt = rs.getString("created_at");
        e.updatedAt = rs.getString("updated_at");
        return e;
    }
}
