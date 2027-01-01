package com.javaweb.activity.model;

/** 系统用户。角色常量与显示名集中定义，供过滤器与界面共用。 */
public class User {
    public static final String ADMIN = "ADMIN";
    public static final String ORGANIZER = "ORGANIZER";
    public static final String STUDENT = "STUDENT";

    public String id;
    public String name;
    public String role;
    public String campus;
    public boolean enabled;

    public boolean is(String role) {
        return role.equals(this.role);
    }

    public String roleLabel() {
        switch (role) {
            case ADMIN: return "校区管理员";
            case ORGANIZER: return "活动主办方";
            case STUDENT: return "学生";
            default: return "用户";
        }
    }
}
