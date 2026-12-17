package com.snkrlab.reportes.kafka;

import com.snkrlab.reportes.repository.VentaRepository;
import com.snkrlab.reportes.service.ReporteService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:eventos-ventas-kafka;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.kafka.listener.auto-startup=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
class EventoVentaKafkaTest {
    private static final String TOPICO = "snkrlab-ventas-registradas";
    private static final String RUTA = "/api/v1/reportes/ventas/eventos-kafka";
    private static final LocalDateTime FECHA_VENTA = LocalDateTime.of(2026, 1, 1, 12, 0);

    @Autowired VentaListener listener;
    @Autowired ReporteService reportes;
    @Autowired VentaRepository ventas;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired MockMvc mvc;

    @BeforeEach
    void limpiarBaseDePruebas() {
        jdbc.update("DELETE FROM eventos_ventas_kafka");
        jdbc.update("DELETE FROM venta_detalles");
        jdbc.update("DELETE FROM ventas");
    }

    @Test
    void conservaLosMetadatosOriginalesAnteReentregasYOmiteVentasPrevias() {
        jdbc.update("INSERT INTO ventas (orden_id, fecha, total) VALUES (?, ?, ?)", 90L, FECHA_VENTA, 1200);
        var antes = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        long offset = 9_007_199_254_740_993L;

        recibir(91L, 3, offset);
        recibir(91L, 3, offset);
        recibir(91L, 3, offset + 1);
        recibir(90L, 2, 1);

        var eventos = reportes.obtenerEventosVentasKafka();
        assertEquals(1, eventos.size());
        var evento = eventos.getFirst();
        assertEquals("91", evento.ordenId());
        assertEquals(4500, evento.total());
        assertEquals(TOPICO, evento.topico());
        assertEquals(3, evento.particion());
        assertEquals(Long.toString(offset), evento.offset());
        assertFalse(evento.fechaProcesamiento().isBefore(antes));
        assertEquals(1, ventas.findById(91L).orElseThrow().getItems().size());
        assertEquals(1200, ventas.findById(90L).orElseThrow().getTotal());
    }

    @Test
    void revierteLaVentaSiFallaElRegistroDelEvento() {
        recibir(91L, 0, 7);

        assertThrows(DataIntegrityViolationException.class, () -> recibir(92L, 0, 7));
        assertFalse(ventas.existsById(92L));
        assertEquals(1, reportes.obtenerEventosVentasKafka().size());

        recibir(92L, 0, 8);
        assertTrue(ventas.existsById(92L));
        assertEquals(2, reportes.obtenerEventosVentasKafka().size());
    }

    @Test
    void devuelveLosUltimos50EventosSoloAlAdministrador() throws Exception {
        for (int segundo = 1; segundo <= 52; segundo++) {
            long ordenId = 53L - segundo;
            recibir(ordenId, 0, segundo);
            jdbc.update("UPDATE eventos_ventas_kafka SET fecha_procesamiento = ? WHERE orden_id = ?",
                    FECHA_VENTA.plusSeconds(segundo), ordenId);
        }

        mvc.perform(get(RUTA)).andExpect(status().isUnauthorized());
        mvc.perform(get(RUTA).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_Cliente"))))
                .andExpect(status().isForbidden());
        mvc.perform(get(RUTA).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_Administrador"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(50))
                .andExpect(jsonPath("$[0].ordenId").value("1"))
                .andExpect(jsonPath("$[0].fechaProcesamiento").value("2026-01-01T12:00:52Z"))
                .andExpect(jsonPath("$[0].offset").value("52"))
                .andExpect(jsonPath("$[49].ordenId").value("50"));
    }

    private void recibir(long ordenId, int particion, long offset) {
        var detalle = new DetalleVentaMensaje(99L, "Producto de prueba", 3, 1500, 4500);
        var venta = new VentaRegistradaMensaje(ordenId, FECHA_VENTA, 4500, List.of(detalle));
        listener.recibir(new ConsumerRecord<>(TOPICO, particion, offset, Long.toString(ordenId),
                json.writeValueAsString(venta)));
    }
}
