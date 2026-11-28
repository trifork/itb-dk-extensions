package com.trifork.ihexdsapi.service;

/** What a Danish CPR number (DDMMYY-SSSS) states about its holder. */
final class Cpr {
    private Cpr() {}

    /** The birth date as {@code yyyyMMdd}, or null when the number is not ten digits. */
    static String birthDate(String cpr) {
        if (cpr == null || !cpr.matches("\\d{10}")) return null;
        int year = Integer.parseInt(cpr.substring(4, 6));
        int serial = Integer.parseInt(cpr.substring(6, 7));
        // The first serial digit and the two-digit year give the century (CPR-kontoret's rule).
        int century =
                serial <= 3
                        ? 1900
                        : serial == 4 || serial == 9
                                ? (year <= 36 ? 2000 : 1900)
                                : year <= 57 ? 2000 : 1800;
        return String.format("%04d%s%s", century + year, cpr.substring(2, 4), cpr.substring(0, 2));
    }

    /** {@code M} for an odd last digit, {@code F} for an even one, {@code U} if not a CPR. */
    static String gender(String cpr) {
        if (cpr == null || !cpr.matches("\\d{10}")) return "U";
        return (cpr.charAt(9) - '0') % 2 == 1 ? "M" : "F";
    }
}
