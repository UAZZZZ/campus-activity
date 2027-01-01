package com.javaweb.activity.util;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;

/**
 * 时间工具：把活动开始时间映射为"星期-时段"槽位，供推荐阶段与学生空闲时段匹配。
 * 时段划分：上午(AM) 08:00-12:00，下午(AFT) 12:00-18:00，晚上(EVE) 18:00-24:00。
 */
public final class TimeUtil {

    private static final String[] WEEK = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};

    private TimeUtil() {
    }

    public static String slotOf(String dateTime) {
        try {
            Date date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse(dateTime);
            Calendar cal = Calendar.getInstance();
            cal.setTime(date);
            int hour = cal.get(Calendar.HOUR_OF_DAY);
            String week = WEEK[cal.get(Calendar.DAY_OF_WEEK) - 1];
            String part;
            if (hour < 12) {
                part = "AM";
            } else if (hour < 18) {
                part = "AFT";
            } else {
                part = "EVE";
            }
            return week + "-" + part;
        } catch (ParseException e) {
            return "";
        }
    }

    public static String weekLabel(String dateTime) {
        try {
            Date date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse(dateTime);
            Calendar cal = Calendar.getInstance();
            cal.setTime(date);
            switch (cal.get(Calendar.DAY_OF_WEEK)) {
                case Calendar.MONDAY: return "周一";
                case Calendar.TUESDAY: return "周二";
                case Calendar.WEDNESDAY: return "周三";
                case Calendar.THURSDAY: return "周四";
                case Calendar.FRIDAY: return "周五";
                case Calendar.SATURDAY: return "周六";
                default: return "周日";
            }
        } catch (ParseException e) {
            return "";
        }
    }

    public static String hourLabel(String dateTime) {
        if (dateTime == null || dateTime.length() < 16) {
            return "";
        }
        return dateTime.substring(11, 16);
    }
}
