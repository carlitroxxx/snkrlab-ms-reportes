package com.snkrlab.reportes.kafka;

import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class VentaKafkaConfig {
    @Bean
    DefaultErrorHandler ventaKafkaErrorHandler() {
        // Mantiene el offset del evento fallido hasta que Reportes confirme su transaccion.
        var handler = new DefaultErrorHandler(new FixedBackOff(5000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.setClassifications(Map.of(), true);
        return handler;
    }
}
