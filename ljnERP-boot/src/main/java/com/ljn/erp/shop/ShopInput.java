package com.ljn.erp.shop;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 请求只携带录入数据。成本、可退量和经手人由服务端确定。 */
public final class ShopInput {
    private ShopInput() {}

    public static class Product {
        public long id;
        public String name, brand, model, spec, category, unit;
        public boolean serial, enabled = true;
        public int low = 3;
        public BigDecimal buy, price;
    }

    public static class Contact {
        public long id;
        public String type, name, phone, person, wechat, address, note;
        public boolean enabled = true;
    }

    public static class Settings {
        public String name, footer;
        public boolean alert;
    }

    public static class Bill {
        public String key, kind, note;
        public int version;
        public long contact, original;
        public BigDecimal paid;
        public boolean draft;
        public List<Line> lines = new ArrayList<>();
    }

    public static class Line {
        public long product, source;
        public String serial, alt, note;
        public int qty;
        public BigDecimal price;
        // 盘点提交完整的实盘清单，服务端重新比对，防止误用过期差异。
        public Integer expected;
        public List<String> codes;
        public List<String> expectedCodes;
    }

    public static class Quote {
        public String title;
        public BigDecimal bid, fee;
        public List<Part> parts;
    }

    public static class Part {
        public String name;
        public int qty;
        public BigDecimal price;
    }

    static void require(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    static String text(String value, int limit) {
        String s = value == null ? "" : value.trim();
        require(s.length() <= limit, "字段长度超过 " + limit + " 个字符");
        return s;
    }

    static String code(String value) {
        String s = text(value, 100).toUpperCase(Locale.ROOT);
        require(!s.matches(".*[,，\\s].*"), "机器编码不能含空白或逗号");
        return s;
    }

    static BigDecimal money(BigDecimal value) {
        require(value != null && value.signum() >= 0 && value.precision() - value.scale() <= 10,
                "金额应为非负数且不超过十位整数");
        try {
            return value.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("金额最多两位小数");
        }
    }
}
