package com.readyroad.readyroadbackend.payment;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

class PaymentConfigurationTest {
    private final PaymentConfiguration config = new PaymentConfiguration();

    private static final java.time.Instant CUTOVER = java.time.Instant.parse("2026-12-03T20:00:00Z");

    private MockEnvironment localizedEnvironment() {
        MockEnvironment env = environment();
        env.setProperty("RIJVIA_CHECKOUT_LOCALIZED_PRICES_ENABLED", "true");
        env.setProperty("RIJVIA_CHECKOUT_LOCALIZED_PRICES_FROM", CUTOVER.toString());
        for (String plan : List.of("1_WEEK", "2_WEEKS", "4_WEEKS")) {
            for (String locale : List.of("AR", "NL", "FR", "EN")) {
                env.setProperty("STRIPE_PRICE_ID_" + plan + "_" + locale, "price_" + plan + "_" + locale);
            }
        }
        return env;
    }

    @Test void disabledLocalizationKeepsOriginalPrices() {
        var settings = config.paymentSettings(environment());
        for (PaymentPlan plan : PaymentPlan.values()) {
            assertThat(settings.usesLocalizedPrices(plan, CUTOVER)).isFalse();
            assertThat(settings.priceId(plan, "ar", CUTOVER)).isEqualTo(settings.priceId(plan));
        }
    }

    @Test void selectsAllLocalizedPricesOnlyFromCutover() {
        var settings = config.paymentSettings(localizedEnvironment());
        for (PaymentPlan plan : List.of(PaymentPlan.RIJVIA_1_WEEK, PaymentPlan.RIJVIA_2_WEEKS, PaymentPlan.RIJVIA_4_WEEKS)) {
            for (String locale : List.of("ar", "nl", "fr", "en")) {
                String expected = "price_" + plan.name().replace("RIJVIA_", "") + "_" + locale.toUpperCase(java.util.Locale.ROOT);
                assertThat(settings.priceId(plan, locale, CUTOVER.minusSeconds(1))).isEqualTo(settings.priceId(plan));
                assertThat(settings.priceId(plan, locale, CUTOVER)).isEqualTo(expected);
                assertThat(settings.priceId(plan, locale, CUTOVER.plusSeconds(1))).isEqualTo(expected);
            }
        }
    }

    @Test void rejectsEachMissingLocalizedPrice() {
        for (String plan : List.of("1_WEEK", "2_WEEKS", "4_WEEKS")) {
            for (String locale : List.of("AR", "NL", "FR", "EN")) {
                String name = "STRIPE_PRICE_ID_" + plan + "_" + locale;
                assertThatThrownBy(() -> config.paymentSettings(localizedEnvironment().withProperty(name, " "))).isInstanceOf(IllegalStateException.class).hasMessageContaining(name);
            }
        }
    }

    @Test void requiresCutoverWhenLocalizationEnabled() {
        assertThatThrownBy(() -> config.paymentSettings(localizedEnvironment().withProperty("RIJVIA_CHECKOUT_LOCALIZED_PRICES_FROM", " "))).isInstanceOf(IllegalStateException.class).hasMessageContaining("RIJVIA_CHECKOUT_LOCALIZED_PRICES_FROM");
    }

    @Test void rejectsInvalidCutover() {
        assertThatThrownBy(() -> config.paymentSettings(localizedEnvironment().withProperty("RIJVIA_CHECKOUT_LOCALIZED_PRICES_FROM", "invalid"))).isInstanceOf(java.time.format.DateTimeParseException.class);
    }

    private MockEnvironment environment() {
        MockEnvironment env = new MockEnvironment();
        for (String name : List.of("STRIPE_SECRET_KEY", "STRIPE_WEBHOOK_SECRET",
                "STRIPE_PRICE_ID_1_WEEK", "STRIPE_PRICE_ID_2_WEEKS", "STRIPE_PRICE_ID_4_WEEKS")) env.setProperty(name, "offline-fixture");
        env.setProperty("APP_BASE_URL", "http://localhost:3000");
        return env;
    }
    @ParameterizedTest
    @ValueSource(strings = {"STRIPE_SECRET_KEY", "STRIPE_WEBHOOK_SECRET",
            "STRIPE_PRICE_ID_1_WEEK", "STRIPE_PRICE_ID_2_WEEKS", "STRIPE_PRICE_ID_4_WEEKS", "APP_BASE_URL"})
    void failsClearlyForEachMissingVariable(String name) {
        MockEnvironment env = environment();
        env.setProperty(name, " ");
        assertThatThrownBy(() -> config.paymentSettings(env)).isInstanceOf(IllegalStateException.class).hasMessageContaining(name);
    }
    @ParameterizedTest @ValueSource(strings = {"javascript:alert(1)", "https://user@example.com", "https://example.com/path", "https://example.com?redirect=evil", "//example.com"})
    void rejectsUnsafeReturnOrigins(String value) {
        assertThatThrownBy(() -> config.paymentSettings(environment().withProperty("APP_BASE_URL", value)))
                .isInstanceOf(IllegalStateException.class);
    }
    @Test void configurationDoesNotPrintSecrets() {
        assertThat(config.paymentSettings(environment()).toString()).doesNotContain("offline-fixture");
    }
}
