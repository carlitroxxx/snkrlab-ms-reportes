package com.snkrlab.reportes.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Entity
@Table(
        name = "eventos_ventas_kafka",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_evento_venta_kafka_posicion",
                columnNames = {"topico", "particion", "kafka_offset"}
        ),
        indexes = @Index(name = "ix_evento_venta_kafka_reciente", columnList = "fecha_procesamiento, orden_id")
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EventoVentaKafka {
    @Id
    @Column(name = "orden_id")
    private Long ordenId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "orden_id", foreignKey = @ForeignKey(name = "fk_evento_venta_kafka_venta"))
    private Venta venta;

    @Column(name = "fecha_procesamiento", nullable = false)
    private LocalDateTime fechaProcesamiento;

    @Column(nullable = false)
    private int total;

    @Column(nullable = false, length = 249)
    private String topico;

    @Column(nullable = false)
    private int particion;

    @Column(name = "kafka_offset", nullable = false)
    private long offset;

    public EventoVentaKafka(Venta venta, String topico, int particion, long offset) {
        this.venta = venta;
        this.fechaProcesamiento = LocalDateTime.now(ZoneOffset.UTC);
        this.total = venta.getTotal();
        this.topico = topico;
        this.particion = particion;
        this.offset = offset;
    }
}
