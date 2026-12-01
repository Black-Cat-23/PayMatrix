package io.github.sye1321.paylab.provider;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoneyTest {

    @Test
    void validMoneyConstructsCorrectly() {
        Money money = new Money(1000, "USD");
        assertEquals(1000, money.minorUnits());
        assertEquals("USD", money.currency());
    }

    @Test
    void rejectsZeroOrNegativeMinorUnits() {
        assertThrows(IllegalArgumentException.class, () -> new Money(0, "USD"));
        assertThrows(IllegalArgumentException.class, () -> new Money(-500, "EUR"));
    }

    @Test
    void rejectsInvalidCurrencyCodes() {
        assertThrows(IllegalArgumentException.class, () -> new Money(100, "US"));
        assertThrows(IllegalArgumentException.class, () -> new Money(100, "USDD"));
        assertThrows(IllegalArgumentException.class, () -> new Money(100, "usd"));
        assertThrows(NullPointerException.class, () -> new Money(100, null));
    }
}

