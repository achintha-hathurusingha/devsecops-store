package com.devops.store.listing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ImeiTest {

    @Test
    void acceptsNumbersWithACorrectCheckDigit() {
        assertThat(Imei.isValid("490154203237518")).isTrue();
        assertThat(Imei.isValid("356938035643809")).isTrue();
    }

    @Test
    void rejectsTyposWrongLengthsAndOtherCharacters() {
        assertThat(Imei.isValid(null)).isFalse();
        assertThat(Imei.isValid("")).isFalse();
        assertThat(Imei.isValid("490154203237519")).isFalse();
        assertThat(Imei.isValid("49015420323751")).isFalse();
        assertThat(Imei.isValid("4901542032375180")).isFalse();
        assertThat(Imei.isValid("49015420323751A")).isFalse();
        assertThat(Imei.isValid("000000000000000")).isFalse();
        // Digits from another script must not slip through.
        assertThat(Imei.isValid("٤90154203237518")).isFalse();
    }
}
