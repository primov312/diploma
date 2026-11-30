package com.rocketcredit.backend.payments;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PaymentConfig {
    /** Serialize installment counts as integers. */
    @Bean public org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer integralTerms() {
        return builder -> builder.featuresToDisable(com.fasterxml.jackson.databind.DeserializationFeature.ACCEPT_FLOAT_AS_INT);
    }
    /** Clock for payment dates (replaced in tests). */
    @Bean public Clock paymentClock() { return Clock.systemUTC(); }
}
