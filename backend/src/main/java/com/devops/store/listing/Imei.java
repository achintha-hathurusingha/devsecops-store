package com.devops.store.listing;

/** Checks the 15-digit serial number of a phone. */
final class Imei {

    private static final int LENGTH = 15;

    private Imei() {}

    /** True for 15 digits whose last digit is the correct Luhn check digit, which catches most typing mistakes. */
    static boolean isValid(String imei) {
        if (imei == null || !imei.matches("[0-9]{" + LENGTH + "}")) {
            return false;
        }
        int sum = 0;
        for (int i = 0; i < LENGTH; i++) {
            int digit = imei.charAt(i) - '0';
            if (i % 2 == 1) {
                digit *= 2;
            }
            sum += digit > 9 ? digit - 9 : digit;
        }
        // All zeros passes the Luhn check but is never a real number.
        return sum > 0 && sum % 10 == 0;
    }
}
