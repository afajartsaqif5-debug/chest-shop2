package com.chestshop;

import java.util.Locale;

/** Money is stored internally as whole cents (long) to avoid floating point errors. */
public final class Money {
    private Money() {
    }

    public static long toCents(double dollars) {
        return Math.round(dollars * 100.0D);
    }

    public static String fmt(long cents) {
        boolean neg = cents < 0;
        long a = Math.abs(cents);
        return (neg ? "-" : "") + "$" + String.format(Locale.US, "%,d.%02d", a / 100L, a % 100L);
    }
}
