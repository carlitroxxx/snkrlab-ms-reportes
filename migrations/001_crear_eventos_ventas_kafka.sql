CREATE TABLE IF NOT EXISTS eventos_ventas_kafka (
    orden_id BIGINT NOT NULL,
    fecha_procesamiento DATETIME(6) NOT NULL,
    total INT NOT NULL,
    topico VARCHAR(249) NOT NULL,
    particion INT NOT NULL,
    kafka_offset BIGINT NOT NULL,
    PRIMARY KEY (orden_id),
    CONSTRAINT uk_evento_venta_kafka_posicion UNIQUE (topico, particion, kafka_offset),
    CONSTRAINT fk_evento_venta_kafka_venta FOREIGN KEY (orden_id) REFERENCES ventas (orden_id),
    INDEX ix_evento_venta_kafka_reciente (fecha_procesamiento, orden_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
