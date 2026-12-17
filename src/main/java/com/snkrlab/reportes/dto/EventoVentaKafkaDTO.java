package com.snkrlab.reportes.dto;

import java.time.Instant;

public record EventoVentaKafkaDTO(
        Instant fechaProcesamiento,
        String ordenId,
        int total,
        String topico,
        int particion,
        String offset
) {}
