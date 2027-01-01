package com.javaweb.activity.service;

import com.javaweb.activity.dao.ActivityDao;
import com.javaweb.activity.dao.EnrollmentDao;
import com.javaweb.activity.dao.RecommendDao;
import com.javaweb.activity.model.Activity;
import com.javaweb.activity.model.Enrollment;
import com.javaweb.activity.model.Profile;
import com.javaweb.activity.util.BizException;
import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 报名服务：把"推荐排序"与"报名资格"两条链路彻底分开。
 *
 * 推荐只回答"你可能喜欢什么"（RecommendEngine）；
 * 报名才回答"你现在能不能报"——名额、时间冲突、报名期，全部在服务端事务内判定。
 * 报名动作在一个事务里完成：行锁读活动 → 资格校验 → 条件更新名额 → 写报名记录。
 */
public final class EnrollmentService {

    private EnrollmentService() {
    }

    /** 报名结果 */
    public static class ApplyResult {
        public String state;
        public int queueNo;
        public String message;
        public int enrolled;
        public int waiting;
    }

    public static ApplyResult apply(String activityId, String studentId) throws SQLException, BizException {
        Connection c = DbUtil.getConnection();
        try {
            c.setAutoCommit(false);
            Activity a = ActivityDao.findForUpdate(c, activityId);
            if (a == null) {
                throw BizException.notFound("活动不存在。");
            }
            if (!"PUBLISHED".equals(a.status)) {
                throw BizException.conflict("活动当前不开放报名。");
            }
            String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
            if (now.compareTo(a.regDeadline) > 0) {
                throw BizException.conflict("报名已截止。");
            }
            Enrollment exist = EnrollmentDao.findOne(c, activityId, studentId);
            if (exist != null && (Enrollment.ENROLLED.equals(exist.state)
                    || Enrollment.WAITLISTED.equals(exist.state))) {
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
            int snapshot = a.version;

            // 乐观锁 + 名额条件：只有 version 未变且未满时，名额才 +1
            boolean gotSeat = ActivityDao.takeSeat(c, activityId, snapshot);
            if (gotSeat) {
                if (exist != null) {
                    EnrollmentDao.transition(c, activityId, studentId, Enrollment.CANCELLED,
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
                    EnrollmentDao.transition(c, activityId, studentId, Enrollment.CANCELLED,
                            Enrollment.WAITLISTED, "");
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
            return result;
        } catch (SQLException | BizException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
            c.close();
        }
    }

    /** 取消报名：释放名额后，立即触发候补递补 */
    public static ApplyResult cancel(String activityId, String studentId) throws SQLException, BizException {
        Connection c = DbUtil.getConnection();
        try {
            c.setAutoCommit(false);
            Enrollment e = EnrollmentDao.findOne(c, activityId, studentId);
            if (e == null || !(Enrollment.ENROLLED.equals(e.state) || Enrollment.WAITLISTED.equals(e.state))) {
                throw BizException.conflict("当前没有可取消的报名记录。");
            }

            boolean wasEnrolled = Enrollment.ENROLLED.equals(e.state);
            EnrollmentDao.transition(c, activityId, studentId, e.state, Enrollment.CANCELLED, "");

            ApplyResult result = new ApplyResult();
            Activity a = ActivityDao.findForUpdate(c, activityId);
            if (wasEnrolled) {
                ActivityDao.releaseSeat(c, activityId);
                a = ActivityDao.findForUpdate(c, activityId);
            } else {
                ActivityDao.adjustWaiting(c, activityId, -1);
                a = ActivityDao.findForUpdate(c, activityId);
            }
            result.state = Enrollment.CANCELLED;
            result.message = wasEnrolled ? "已取消报名，名额已释放，候补队列已复核。" : "已退出候补队列。";

            // 释放正式名额后，按候补顺序逐个复核资格并递补
            if (wasEnrolled) {
                promote(c, activityId);
                a = ActivityDao.findForUpdate(c, activityId);
            }
            result.enrolled = a.enrolled;
            result.waiting = a.waiting;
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
     * 候补递补：按队列序号逐个复核，跳过不合格者并写明理由，直到名额填满或队列耗尽。
     * 每一步都在同一事务与行锁下完成，保证"跳过"和"递补"要么一起成功、要么一起回滚。
     */
    private static void promote(Connection c, String activityId) throws SQLException, BizException {
        Activity a = ActivityDao.findForUpdate(c, activityId);
        int free = a.capacity - a.enrolled;
        if (free <= 0) {
            return;
        }
        List<Enrollment> queue = EnrollmentDao.waitlist(c, activityId);
        for (Enrollment e : queue) {
            if (free <= 0) {
                break;
            }
            Activity fresh = ActivityDao.findForUpdate(c, activityId);
            String reason = checkEligibility(c, e.studentId, fresh);
            if (reason != null) {
                // 资格不符：标记为 SKIPPED 并记录原因，保留痕迹不删除
                EnrollmentDao.transition(c, activityId, e.studentId,
                        Enrollment.WAITLISTED, Enrollment.SKIPPED, reason);
                ActivityDao.adjustWaiting(c, activityId, -1);
                continue;
            }
            // 有资格：CAS 占用名额 + 状态转正式（版本已在行锁下读取）
            boolean ok = ActivityDao.takeSeat(c, activityId, fresh.version);
            if (!ok) {
                continue;
            }
            EnrollmentDao.transition(c, activityId, e.studentId,
                    Enrollment.WAITLISTED, Enrollment.ENROLLED, "");
            ActivityDao.adjustWaiting(c, activityId, -1);
            free--;
        }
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
            if (other == null || !"PUBLISHED".equals(other.status)) {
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

    /** 报名名单（供主办方/管理员查看） */
    public static List<Map<String, Object>> roster(String activityId) throws SQLException {
        List<Map<String, Object>> result = new java.util.ArrayList<>();
        for (Enrollment e : EnrollmentDao.listByActivity(activityId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("studentId", e.studentId);
            row.put("state", e.state);
            row.put("queueNo", e.queueNo);
            row.put("skipReason", e.skipReason);
            row.put("updatedAt", e.updatedAt);
            result.add(row);
        }
        return result;
    }
}
