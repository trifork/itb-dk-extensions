package com.trifork.ihexdsapi.service;

/** What a Danish CPR number (DDMMYY-SSSS) states about its holder. */
final class Cpr {
    private Cpr() {}

    private static final java.util.regex.Pattern TEN_DIGITS =
            java.util.regex.Pattern.compile("\\d{10}");

    /** True for exactly ten digits. */
    static boolean isValid(String cpr) {
        return cpr != null && TEN_DIGITS.matcher(cpr).matches();
    }

    /** The birth date as {@code yyyyMMdd}, or null when the number is not ten digits. */
    static String birthDate(String cpr) {
        if (!isValid(cpr)) return null;
        int year = Integer.parseInt(cpr.substring(4, 6));
        int serial = Integer.parseInt(cpr.substring(6, 7));
        return String.format(
                "%04d%s%s", century(serial, year) + year, cpr.substring(2, 4), cpr.substring(0, 2));
    }

    /** The century from the first serial digit and the two-digit year (CPR-kontoret's rule). */
    private static int century(int serial, int year) {
        return switch (serial) {
            case 0, 1, 2, 3 -> 1900;
            case 4, 9 -> year <= 36 ? 2000 : 1900;
            default -> year <= 57 ? 2000 : 1800;
        };
    }

    /** {@code M} for an odd last digit, {@code F} for an even one, {@code U} if not a CPR. */
    static String gender(String cpr) {
        if (!isValid(cpr)) return "U";
        return (cpr.charAt(9) - '0') % 2 == 1 ? "M" : "F";
    }
}
