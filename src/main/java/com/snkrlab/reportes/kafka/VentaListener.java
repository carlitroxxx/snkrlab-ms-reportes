package com.snkrlab.reportes.kafka;

import com.snkrlab.reportes.service.ReporteService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class VentaListener {
    private static final Logger log = LoggerFactory.getLogger(VentaListener.class);
    private final ReporteService reportes;
    private final JsonMapper json;

    VentaListener(ReporteService reportes, JsonMapper json) {
        this.reportes = reportes;
        this.json = json;
    }

    @KafkaListener(topics = "${snkrlab.kafka.ventas-topic}")
    void recibir(ConsumerRecord<String, String> registro) {
        VentaRegistradaMensaje venta = json.readValue(registro.value(), VentaRegistradaMensaje.class);
        if (venta == null || venta.getOrdenId() == null || venta.getOrdenId() <= 0
                || !venta.getOrdenId().toString().equals(registro.key())
                || venta.getFecha() == null || venta.getTotal() == null
                || venta.getItems() == null || venta.getItems().isEmpty()) {
            throw new IllegalArgumentException("Evento de venta incompleto o con clave incoherente");
        }

        if (reportes.registrarVenta(venta, registro.topic(), registro.partition(), registro.offset())) {
            log.info("Venta {} registrada en Reportes topic={} particion={} offset={}",
                    venta.getOrdenId(), registro.topic(), registro.partition(), registro.offset());
        }
    }
}
