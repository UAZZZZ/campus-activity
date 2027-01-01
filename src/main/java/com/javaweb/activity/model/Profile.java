package com.javaweb.activity.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 学生画像：兴趣标签与空闲时段。提供逗号分隔字符串的解析。 */
public class Profile {
    public String studentId;
    public String campus = "";
    public String interests = "";
    public String freeSlots = "";

    public List<String> interestList() {
        return split(interests);
    }

    public List<String> slotList() {
        return split(freeSlots);
    }

    private static List<String> split(String text) {
        if (text == null || text.trim().isEmpty()) {
            return new ArrayList<>();
        }
        List<String> result = new ArrayList<>();
        for (String part : Arrays.asList(text.split(","))) {
            String value = part.trim();
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }
}
