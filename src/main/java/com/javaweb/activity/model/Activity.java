package com.javaweb.activity.model;

/** 活动实体。enrolled 与 waiting 分列，容量校验只针对正式名额。 */
public class Activity {
    public String id;
    public String organizerId;
    public String title;
    public String category;
    public String campus;
    public String location;
    public String startTime;
    public String endTime;
    public String regDeadline;
    public int capacity;
    public int enrolled;
    public int waiting;
    public String status;
    public int version;

    public boolean isFull() {
        return enrolled >= capacity;
    }
}
