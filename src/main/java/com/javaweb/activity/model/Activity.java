package com.javaweb.activity.model;

import java.util.ArrayList;
import java.util.List;

/** 活动实体。enrolled 与 waiting 分列，容量校验只针对正式名额。 */
public class Activity {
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
    public int enrolled;
    public int waiting;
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
