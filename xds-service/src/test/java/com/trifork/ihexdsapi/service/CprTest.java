package com.trifork.ihexdsapi.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CprTest {
    @Test
    void readsBirthDateFromTheCenturyRule() {
        assertEquals("19030201", Cpr.birthDate("0102030405")); // serial 0xxx: 1900s
        assertEquals("20050615", Cpr.birthDate("1506054001")); // serial 4xxx, year <= 36: 2000s
        assertEquals("19501010", Cpr.birthDate("1010504001")); // serial 4xxx, year > 36: 1900s
        assertEquals("18581010", Cpr.birthDate("1010585001")); // serial 5xxx, year > 57: 1800s
        assertEquals("20100101", Cpr.birthDate("0101105001")); // serial 5xxx, year <= 57: 2000s
    }

    @Test
    void oddLastDigitIsMaleEvenIsFemale() {
        assertEquals("M", Cpr.gender("0102030405"));
        assertEquals("F", Cpr.gender("0102030406"));
        assertEquals("U", Cpr.gender("abc"));
        assertNull(Cpr.birthDate(null));
    }
}
