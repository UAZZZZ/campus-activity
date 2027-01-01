package com.javaweb.activity.service;

import com.javaweb.activity.dao.ActivityDao;
import com.javaweb.activity.dao.EnrollmentDao;
import com.javaweb.activity.dao.NotificationDao;
import com.javaweb.activity.dao.RecommendDao;
import com.javaweb.activity.model.Activity;
import com.javaweb.activity.model.Enrollment;
import com.javaweb.activity.model.Profile;
import com.javaweb.activity.util.BizException;
import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 报名服务：把"推荐排序"与"报名资格"两条链路彻底分开。
 *
 * 推荐只回答"你可能喜欢什么"（RecommendEngine）；
 * 报名才回答"你现在能不能报"——名额、时间冲突、报名期、报名条件、名额上限，全部在服务端事务内判定。
 * 报名动作在一个事务里完成：行锁读活动 → 资格校验 → 条件更新名额 → 写报名记录。
 *
 * 候补递补采用"待确认名额"机制（类似真实抢课/抢票系统）：
 * 名额释放后系统向前一位有资格的候补者发放 OFFERED，学生须在 30 分钟内确认，
 * 逾期自动 EXPIRED 并顺延给下一位；整个过程在行锁下推进，不会超额也不会漏人。
 */
public final class EnrollmentService {

    /** 每人同时最多持有的未开始活动正式名额数（防占坑） */
    public static final int MAX_ACTIVE_SEATS = 3;
    /** 活动开始前多少分钟内不允许取消报名 */
    public static final int CANCEL_LOCK_MINUTES = 120;

    private static final String FMT = "yyyy-MM-dd HH:mm:ss";

    private EnrollmentService() {
    }

    /** 报名结果 */
    public static class ApplyResult {
        public String state;
        public int queueNo;
        public String message;
        public int enrolled;
        public int waiting;
        public String offerDeadline;
    }

    public static ApplyResult apply(String activityId, String studentId) throws SQLException, BizException {
        Connection c = DbUtil.getConnection();
        List<String[]> notes = new ArrayList<>();
        try {
            c.setAutoCommit(false);
            Activity a = ActivityDao.findForUpdate(c, activityId);
            if (a == null) {
                throw BizException.notFound("活动不存在。");
            }
            if (!Activity.PUBLISHED.equals(a.status)) {
                throw BizException.conflict("活动当前不开放报名。");
            }
            String now = now();
            if (now.compareTo(a.regDeadline) > 0) {
                throw BizException.conflict("报名已截止。");
            }
            if (now.compareTo(a.startTime) >= 0) {
                throw BizException.conflict("活动已开始，无法报名。");
            }
            Enrollment exist = EnrollmentDao.findOne(c, activityId, studentId);
            if (exist != null && (Enrollment.ENROLLED.equals(exist.state)
                    || Enrollment.WAITLISTED.equals(exist.state)
                    || Enrollment.OFFERED.equals(exist.state))) {
                throw BizException.conflict("你已报名或已在候补队列中，请勿重复提交。");
            }

            // 资格校验一：报名条件（限校区、兴趣标签要求），不满足直接拒绝
            String condition = checkCondition(a, ActivityDao.profileOf(studentId));
            if (condition != null) {
                throw BizException.conflict(condition + "。");
            }

            // 资格校验二：时间冲突（与已报名活动的时间段重叠）
            String conflict = findConflict(c, studentId, a);
            if (conflict != null) {
                throw BizException.conflict("与你已报名的活动「" + conflict + "」时间冲突。");
            }

            ApplyResult result = new ApplyResult();
            boolean seatAvailable = a.enrolled < a.capacity;

            // 规则：每人同时最多持有 3 个未开始活动的正式名额（仅限制会占到正式名额的报名，候补不占名额）
            if (seatAvailable && EnrollmentDao.activeSeatCount(c, studentId) >= MAX_ACTIVE_SEATS) {
                throw BizException.conflict("每人最多同时持有 " + MAX_ACTIVE_SEATS
                        + " 个未开始活动的正式名额，请先取消其他活动后再报名。");
            }

            int snapshot = a.version;
            // 乐观锁 + 名额条件：只有 version 未变且未满时，名额才 +1
            boolean gotSeat = seatAvailable && ActivityDao.takeSeat(c, activityId, snapshot);
            if (gotSeat) {
                if (exist != null) {
                    EnrollmentDao.transition(c, activityId, studentId, exist.state,
                            Enrollment.ENROLLED, "");
                } else {
                    EnrollmentDao.insert(c, activityId, studentId, Enrollment.ENROLLED, 0);
                }
                result.state = Enrollment.ENROLLED;
                result.message = "报名成功，已占用正式名额。";
                result.enrolled = a.enrolled + 1;
                result.waiting = a.waiting;
            } else {
                // 名额已满或版本冲突（并发下他人抢走）→ 进入候补
                int queueNo = EnrollmentDao.nextQueueNo(c, activityId);
                if (exist != null) {
                    EnrollmentDao.reWaitlist(c, activityId, studentId, exist.state, queueNo);
                } else {
                    EnrollmentDao.insert(c, activityId, studentId, Enrollment.WAITLISTED, queueNo);
                }
                ActivityDao.adjustWaiting(c, activityId, 1);
                result.state = Enrollment.WAITLISTED;
                result.queueNo = queueNo;
                result.message = "名额已满，已进入候补队列，序号 " + queueNo + "。";
                result.enrolled = a.enrolled;
                result.waiting = a.waiting + 1;
            }

            RecommendDao.trace(studentId, activityId, 0, 0, 0, 0, "报名动作：资格校验通过");
            c.commit();
            flushNotes(notes);
            return result;
        } catch (SQLException | BizException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
            c.close();
        }
    }

    /** 取消报名 / 放弃候补 / 放弃递补名额；释放名额后按候补顺序发放待确认名额 */
    public static ApplyResult cancel(String activityId, String studentId) throws SQLException, BizException {
        Connection c = DbUtil.getConnection();
        List<String[]> notes = new ArrayList<>();
        try {
            c.setAutoCommit(false);
            Enrollment e = EnrollmentDao.findOne(c, activityId, studentId);
            if (e == null || !(Enrollment.ENROLLED.equals(e.state)
                    || Enrollment.WAITLISTED.equals(e.state)
                    || Enrollment.OFFERED.equals(e.state))) {
                throw BizException.conflict("当前没有可取消的报名记录。");
            }

            Activity a = ActivityDao.findForUpdate(c, activityId);
            boolean wasEnrolled = Enrollment.ENROLLED.equals(e.state);
            boolean wasSeat = wasEnrolled || Enrollment.OFFERED.equals(e.state);

            // 规则：活动开始后或开始前 2 小时内，不允许取消正式名额（防临时放鸽子、占坑）
            if (wasEnrolled && a != null) {
                String now = now();
                if (now.compareTo(a.startTime) >= 0) {
                    throw BizException.conflict("活动已开始，无法取消报名。");
                }
                if (minutesBetween(now, a.startTime) < CANCEL_LOCK_MINUTES) {
                    throw BizException.conflict("活动开始前 " + (CANCEL_LOCK_MINUTES / 60) + " 小时内不允许取消报名。");
                }
            }

            String remark = Enrollment.OFFERED.equals(e.state) ? "主动放弃递补名额" : "";
            EnrollmentDao.transition(c, activityId, studentId, e.state, Enrollment.CANCELLED, remark);

            ApplyResult result = new ApplyResult();
            if (wasSeat) {
                ActivityDao.releaseSeat(c, activityId);
            } else {
                ActivityDao.adjustWaiting(c, activityId, -1);
            }
            // 释放正式名额 / 放弃待确认名额后，按候补顺序发放下一位
            if (wasSeat) {
                offerNext(c, activityId, notes);
            }
            a = ActivityDao.findForUpdate(c, activityId);
            result.state = Enrollment.CANCELLED;
            result.message = wasEnrolled ? "已取消报名，名额已释放，候补队列已复核。"
                    : (Enrollment.OFFERED.equals(e.state) ? "已放弃名额，系统已顺延给下一位候补同学。" : "已退出候补队列。");
            result.enrolled = a.enrolled;
            result.waiting = a.waiting;
            c.commit();
            flushNotes(notes);
            return result;
        } catch (SQLException | BizException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
            c.close();
        }
    }

    /** 学生确认递补名额：OFFERED → ENROLLED，需在确认截止时间之前 */
    public static ApplyResult confirmOffer(String activityId, String studentId) throws SQLException, BizException {
        Connection c = DbUtil.getConnection();
        try {
            c.setAutoCommit(false);
            Enrollment e = EnrollmentDao.findOne(c, activityId, studentId);
            if (e == null) {
                throw BizException.notFound("报名记录不存在。");
            }
            if (Enrollment.ENROLLED.equals(e.state)) {
                throw BizException.conflict("你已确认过名额，无需重复确认。");
            }
            if (!Enrollment.OFFERED.equals(e.state)) {
                throw BizException.conflict("当前没有待确认的名额。");
            }
            boolean ok = EnrollmentDao.confirm(c, activityId, studentId);
            if (!ok) {
                throw BizException.conflict("确认已超时，名额已失效并顺延给下一位候补同学。");
            }
            ApplyResult result = new ApplyResult();
            result.state = Enrollment.ENROLLED;
            result.message = "已确认名额，报名成功。";
            c.commit();
            return result;
        } catch (SQLException | BizException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
            c.close();
        }
    }

    /**
     * 处理超时未确认的递补名额：OFFERED → EXPIRED，释放名额并顺延给下一位。
     * 由 LifecycleService 在每次接口请求时惰性触发，单条记录在独立事务 + 活动行锁下处理。
     */
    public static void processExpiredOffers() throws SQLException {
        List<Enrollment> expired = EnrollmentDao.expiredOffers();
        for (Enrollment e : expired) {
            Connection c = DbUtil.getConnection();
            List<String[]> notes = new ArrayList<>();
            try {
                c.setAutoCommit(false);
                Activity a = ActivityDao.findForUpdate(c, e.activityId);
                boolean ok = EnrollmentDao.expireOffer(c, e.activityId, e.studentId);
                if (ok && a != null) {
                    ActivityDao.releaseSeat(c, e.activityId);
                    notes.add(new String[]{e.studentId, "名额确认超时",
                            "你获得的「" + a.title + "」递补名额因超过 " + EnrollmentDao.OFFER_TTL_MINUTES
                                    + " 分钟未确认已失效，名额已顺延给下一位候补同学。"});
                    offerNext(c, e.activityId, notes);
                }
                c.commit();
                flushNotes(notes);
            } catch (SQLException ex) {
                c.rollback();
            } finally {
                c.setAutoCommit(true);
                c.close();
            }
        }
    }

    /**
     * 候补递补：按队列序号逐个复核，跳过不合格者并写明理由，合格者发放待确认名额（OFFERED）。
     * 每一步都在同一事务与活动行锁下完成，保证"跳过 / 发名额 / 扣名额"原子生效。
     */
    private static void offerNext(Connection c, String activityId, List<String[]> notes) throws SQLException {
        for (int guard = 0; guard < 200; guard++) {
            Activity a = ActivityDao.findForUpdate(c, activityId);
            if (!Activity.PUBLISHED.equals(a.status) || a.enrolled >= a.capacity) {
                return;
            }
            List<Enrollment> queue = EnrollmentDao.waitlist(c, activityId);
            if (queue.isEmpty()) {
                return;
            }
            boolean progressed = false;
            for (Enrollment e : queue) {
                Activity fresh = ActivityDao.findForUpdate(c, activityId);
                if (!Activity.PUBLISHED.equals(fresh.status) || fresh.enrolled >= fresh.capacity) {
                    return;
                }
                String reason = checkEligibility(c, e.studentId, fresh);
                if (reason != null) {
                    // 资格不符：标记为 SKIPPED 并记录原因，保留痕迹不删除
                    EnrollmentDao.transition(c, activityId, e.studentId,
                            Enrollment.WAITLISTED, Enrollment.SKIPPED, reason);
                    ActivityDao.adjustWaiting(c, activityId, -1);
                    notes.add(new String[]{e.studentId, "候补递补被跳过",
                            "你候补的活动「" + fresh.title + "」在递补复核时被跳过：" + reason + "。"});
                    progressed = true;
                    continue;
                }
                // 有资格：CAS 占用名额 + 发放待确认名额（OFFERED，30 分钟内确认）
                boolean ok = ActivityDao.takeSeat(c, activityId, fresh.version);
                if (!ok) {
                    continue;
                }
                boolean offered = EnrollmentDao.offer(c, activityId, e.studentId);
                if (!offered) {
                    // 状态已被并发改变（如学生已自行退出候补）：归还名额，继续看下一位
                    ActivityDao.releaseSeat(c, activityId);
                    progressed = true;
                    continue;
                }
                ActivityDao.adjustWaiting(c, activityId, -1);
                notes.add(new String[]{e.studentId, "候补递补待确认",
                        "你候补的活动「" + fresh.title + "」已获得名额，请在 " + EnrollmentDao.OFFER_TTL_MINUTES
                                + " 分钟内确认，逾期名额将顺延给下一位候补同学。"});
                progressed = true;
                break;
            }
            if (!progressed) {
                return;
            }
        }
    }

    /** 主办方取消活动：清空报名与候补并逐个通知；与报名共用活动行锁，避免边取消边报名 */
    public static void cancelActivity(String activityId, String organizerId) throws SQLException, BizException {
        Connection c = DbUtil.getConnection();
        List<String[]> notes = new ArrayList<>();
        try {
            c.setAutoCommit(false);
            Activity a = ActivityDao.findForUpdate(c, activityId);
            if (a == null) {
                throw BizException.notFound("活动不存在。");
            }
            if (!organizerId.equals(a.organizerId)) {
                throw BizException.forbidden("只能取消自己发布的活动。");
            }
            if (Activity.CANCELLED.equals(a.status)) {
                throw BizException.conflict("活动已经取消过了。");
            }
            if (!Activity.PENDING.equals(a.status) && !Activity.PUBLISHED.equals(a.status)) {
                throw BizException.conflict("活动已结束，无法取消。");
            }
            if (now().compareTo(a.startTime) >= 0) {
                throw BizException.conflict("活动已开始，无法取消。");
            }
            for (Enrollment e : EnrollmentDao.listByActivity(activityId)) {
                boolean active = Enrollment.ENROLLED.equals(e.state)
                        || Enrollment.WAITLISTED.equals(e.state)
                        || Enrollment.OFFERED.equals(e.state);
                if (!active) {
                    continue;
                }
                EnrollmentDao.transition(c, activityId, e.studentId, e.state,
                        Enrollment.CANCELLED, "主办方取消活动");
                notes.add(new String[]{e.studentId, "活动取消通知",
                        "你报名/候补的活动「" + a.title + "」已被主办方取消，无需到现场参加。"});
            }
            String sql = "UPDATE activity SET status='CANCELLED', enrolled=0, waiting=0, checkin_open=0, "
                    + "version=version+1 WHERE id=?";
            try (java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, activityId);
                ps.executeUpdate();
            }
            c.commit();
            flushNotes(notes);
        } catch (SQLException | BizException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
            c.close();
        }
    }

    /** 现场签到：已报名学生输入主办方现场公布的 6 位签到码完成签到 */
    public static ApplyResult checkin(String activityId, String studentId, String code) throws SQLException, BizException {
        String input = code == null ? "" : code.trim();
        if (input.isEmpty()) {
            throw BizException.badRequest("请输入签到码。");
        }
        Activity a = ActivityDao.findById(activityId);
        if (a == null) {
            throw BizException.notFound("活动不存在。");
        }
        if (!a.checkinOpen) {
            throw BizException.conflict("活动尚未开启现场签到。");
        }
        Enrollment e = EnrollmentDao.findOne(activityId, studentId);
        if (e == null || !Enrollment.ENROLLED.equals(e.state)) {
            throw BizException.conflict("仅报名成功且未取消的同学可以签到。");
        }
        if (e.attended) {
            throw BizException.conflict("你已完成签到，请勿重复签到。");
        }
        if (!a.checkinCode.equals(input)) {
            throw BizException.conflict("签到码不正确，请核对主办方现场公布的 6 位数字。");
        }
        boolean ok = EnrollmentDao.checkin(activityId, studentId);
        if (!ok) {
            throw BizException.conflict("签到失败，请稍后重试。");
        }
        ApplyResult result = new ApplyResult();
        result.state = "CHECKED_IN";
        result.message = "签到成功，欢迎参加「" + a.title + "」。";
        return result;
    }

    /** 资格复核：报名条件 + 时间冲突，返回不合格理由；通过返回 null */
    static String checkEligibility(Connection c, String studentId, Activity target)
            throws SQLException {
        String condition = checkCondition(target, ActivityDao.profileOf(studentId));
        if (condition != null) {
            return condition + "，跳过递补";
        }
        String conflict = findConflict(c, studentId, target);
        return conflict == null ? null : "与已报名活动「" + conflict + "」时间冲突，跳过递补";
    }

    /**
     * 报名条件校验：主办方在活动上设置的限校区与兴趣标签要求。
     * 返回可读的不符合原因，符合条件返回 null。报名与候补递补共用此判定。
     */
    public static String checkCondition(Activity a, Profile profile) {
        if (a.eligibilityCampus != null && !a.eligibilityCampus.isEmpty()
                && !a.eligibilityCampus.equals(profile.campus)) {
            return "不符合报名条件：本活动仅限" + a.eligibilityCampus + "学生报名";
        }
        if (a.eligibilityTag != null && !a.eligibilityTag.isEmpty()
                && !profile.interestList().contains(a.eligibilityTag)) {
            return "不符合报名条件：本活动要求对「" + a.eligibilityTag + "」感兴趣，请先完善兴趣画像";
        }
        return null;
    }

    /** 扫描学生已报名活动，判断是否存在时间段重叠 */
    private static String findConflict(Connection c, String studentId, Activity target)
            throws SQLException {
        List<String> ids = EnrollmentDao.enrolledActivityIds(c, studentId);
        for (String id : ids) {
            if (id.equals(target.id)) {
                continue;
            }
            Activity other = ActivityDao.findById(id);
            if (other == null || !Activity.PUBLISHED.equals(other.status)) {
                continue;
            }
            if (overlap(target.startTime, target.endTime, other.startTime, other.endTime)) {
                return other.title;
            }
        }
        return null;
    }

    /** 半开区间重叠判断：[s1,e1) 与 [s2,e2) 相交 */
    static boolean overlap(String s1, String e1, String s2, String e2) {
        return s1.compareTo(e2) < 0 && s2.compareTo(e1) < 0;
    }

    /** 报名名单（供主办方/管理员查看与导出） */
    public static List<Map<String, Object>> roster(String activityId) throws SQLException {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Enrollment e : EnrollmentDao.listByActivity(activityId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("studentId", e.studentId);
            row.put("studentName", e.studentName == null ? "" : e.studentName);
            row.put("campus", e.campus == null ? "" : e.campus);
            row.put("state", e.state);
            row.put("queueNo", e.queueNo);
            row.put("skipReason", e.skipReason);
            row.put("offerDeadline", e.offerDeadline == null ? "" : e.offerDeadline);
            row.put("attended", e.attended);
            row.put("checkinAt", e.checkinAt == null ? "" : e.checkinAt);
            row.put("updatedAt", e.updatedAt);
            result.add(row);
        }
        return result;
    }

    /** 报名名单导出 CSV（UTF-8，调用方写响应时加 BOM 防 Excel 乱码） */
    public static String rosterCsv(String activityId) throws SQLException {
        StringBuilder sb = new StringBuilder();
        sb.append("学号,姓名,校区,报名状态,候补序号,备注,是否签到,签到时间\r\n");
        for (Map<String, Object> r : roster(activityId)) {
            sb.append(csv(r.get("studentId"))).append(',')
                    .append(csv(r.get("studentName"))).append(',')
                    .append(csv(r.get("campus"))).append(',')
                    .append(csv(stateLabel(String.valueOf(r.get("state"))))).append(',')
                    .append(csv(r.get("queueNo"))).append(',')
                    .append(csv(r.get("skipReason"))).append(',')
                    .append(csv(Boolean.TRUE.equals(r.get("attended")) ? "是" : "否")).append(',')
                    .append(csv(r.get("checkinAt"))).append("\r\n");
        }
        return sb.toString();
    }

    public static String stateLabel(String state) {
        switch (state) {
            case Enrollment.ENROLLED: return "已报名";
            case Enrollment.WAITLISTED: return "候补中";
            case Enrollment.OFFERED: return "待确认名额";
            case Enrollment.SKIPPED: return "递补跳过";
            case Enrollment.EXPIRED: return "确认超时";
            case Enrollment.CANCELLED: return "已取消";
            default: return state;
        }
    }

    private static String csv(Object value) {
        String s = value == null ? "" : String.valueOf(value);
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static String now() {
        return new SimpleDateFormat(FMT).format(new Date());
    }

    private static long minutesBetween(String from, String to) {
        try {
            SimpleDateFormat f = new SimpleDateFormat(FMT);
            return (f.parse(to).getTime() - f.parse(from).getTime()) / 60000L;
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }

    /** 事务提交后再发通知：避免回滚时"通知已发、状态没变" */
    private static void flushNotes(List<String[]> notes) {
        for (String[] n : notes) {
            try {
                NotificationDao.notify(n[0], n[1], n[2]);
            } catch (SQLException ignored) {
            }
        }
    }
}
