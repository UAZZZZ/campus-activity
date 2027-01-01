package com.javaweb.activity.model;

import java.util.ArrayList;
import java.util.List;

/** 活动实体。enrolled 与 waiting 分列，容量校验只针对正式名额。 */
public class Activity {
    public static final String PENDING = "PENDING";
    public static final String PUBLISHED = "PUBLISHED";
    public static final String REJECTED = "REJECTED";
    public static final String ENDED = "ENDED";
    public static final String CANCELLED = "CANCELLED";

    public String id;
    public String organizerId;
    public String title;
    public String category;
    public String campus;
    public String location;
    public String description = "";
    public String startTime;
    public String endTime;
    public String regDeadline;
    public int capacity;
    /** 报名条件：限校区（空表示不限） */
    public String eligibilityCampus = "";
    /** 报名条件：兴趣标签要求（空表示不限） */
    public String eligibilityTag = "";
    /** 审核意见 / 驳回原因 */
    public String reviewRemark = "";
    /** 现场签到码（6 位数字），仅主办方与管理员可见 */
    public String checkinCode = "";
    /** 是否开启现场签到 */
    public boolean checkinOpen;
    public int enrolled;
    public int waiting;
    /** 已签到人数（统计字段，仅部分查询填充） */
    public int attended;
    public String status;
    public int version;

    public boolean isFull() {
        return enrolled >= capacity;
    }

    /** 报名条件的可读描述，空串表示无附加条件 */
    public String eligibilityText() {
        List<String> parts = new ArrayList<>();
        if (eligibilityCampus != null && !eligibilityCampus.isEmpty()) {
            parts.add("仅限" + eligibilityCampus + "学生");
        }
        if (eligibilityTag != null && !eligibilityTag.isEmpty()) {
            parts.add("兴趣需含「" + eligibilityTag + "」");
        }
        return String.join("；", parts);
    }
}
