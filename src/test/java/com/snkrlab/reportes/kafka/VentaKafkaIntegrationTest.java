package com.snkrlab.reportes.kafka;

import com.snkrlab.reportes.controller.ExportacionController;
import com.snkrlab.reportes.model.Exportacion;
import com.snkrlab.reportes.repository.VentaRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.json.JsonMapper;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "VENTAS_KAFKA_IT", matches = "true")
@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout = 2")
class VentaKafkaIntegrationTest {
    @Autowired VentaRepository ventas;
    @Autowired ExportacionController exportaciones;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired DefaultErrorHandler erroresKafka;
    @Autowired JsonMapper json;
    @Value("${spring.kafka.bootstrap-servers}") String bootstrap;
    @Value("${snkrlab.kafka.ventas-topic}") String topico;

    @Test
    @EnabledIfEnvironmentVariable(named = "VENTAS_KAFKA_E2E_ID", matches = "[0-9]+")
    void consumeLaVentaEmitidaPorOrdenes() {
        long ordenId = Long.parseLong(System.getenv("VENTAS_KAFKA_E2E_ID"));
        await().atMost(30, TimeUnit.SECONDS).until(() -> ventas.existsById(ordenId));
        var venta = ventas.findById(ordenId).orElseThrow();
        assertEquals(4500, venta.getTotal());
        assertEquals(99L, venta.getItems().getFirst().getProductoId());
        assertEquals(3, venta.getItems().getFirst().getCantidad());
    }

    @Test
    void reentregaUnaVentaSinDuplicarLaVentaNiSusDetalles() throws Exception {
        long id = ThreadLocalRandom.current().nextLong(1_000_000, Long.MAX_VALUE - 1);
        var detalle = new DetalleVentaMensaje(99L, "Producto de integración", 2, 1500, 3000);
        var venta = new VentaRegistradaMensaje(id, LocalDateTime.now(), 3000, List.of(detalle));
        try (var producer = new KafkaProducer<>(Map.of("bootstrap.servers", bootstrap, "acks", "all"),
                new StringSerializer(), new StringSerializer())) {
            String mensaje = json.writeValueAsString(venta);
            var original = producer.send(new ProducerRecord<>(topico, Long.toString(id), mensaje))
                    .get(10, TimeUnit.SECONDS);
            producer.send(new ProducerRecord<>(topico, Long.toString(id), mensaje)).get(10, TimeUnit.SECONDS);
            long idPosterior = id + 1;
            var posterior = new VentaRegistradaMensaje(idPosterior, venta.getFecha(), venta.getTotal(), venta.getItems());
            producer.send(new ProducerRecord<>(topico, original.partition(), Long.toString(idPosterior),
                    json.writeValueAsString(posterior))).get(10, TimeUnit.SECONDS);
            await().atMost(30, TimeUnit.SECONDS).until(() -> ventas.existsById(idPosterior));
        }
        assertEquals(3000, ventas.findById(id).orElseThrow().getTotal());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM venta_detalles WHERE orden_id = ?",
                Integer.class, id));
    }

    @Test
    void exportacionesSiguenUsandoRabbit() {
        var usuario = Jwt.withTokenValue("prueba").header("alg", "RS256").claim("oid", "ventas-kafka-it").build();
        var solicitud = exportaciones.solicitar(usuario, Exportacion.Tipo.VENTAS, null, null);
        assertEquals(202, solicitud.getStatusCode().value());
        String id = solicitud.getBody().getId();
        await().atMost(15, TimeUnit.SECONDS)
                .until(() -> exportaciones.estado(id, usuario).getEstado() == Exportacion.Estado.LISTO);
        assertNotNull(exportaciones.estado(id, usuario).getNombreArchivo());
    }

    @Test
    void reintentaDespuesDeUnBloqueoRealDeMySql() throws Exception {
        long id = ThreadLocalRandom.current().nextLong(1_000_000, Long.MAX_VALUE - 1);
        var detalle = new DetalleVentaMensaje(99L, "Producto de integración", 2, 1500, 3000);
        var venta = new VentaRegistradaMensaje(id, LocalDateTime.now(), 3000, List.of(detalle));
        var fallo = new CountDownLatch(1);
        erroresKafka.setRetryListeners((registro, error, intento) -> {
            if (Long.toString(id).equals(registro.key())) fallo.countDown();
        });
        try (var conexion = dataSource.getConnection();
             var producer = new KafkaProducer<>(Map.of("bootstrap.servers", bootstrap, "acks", "all"),
                     new StringSerializer(), new StringSerializer())) {
            conexion.setAutoCommit(false);
            try (var bloqueo = conexion.prepareStatement("INSERT INTO ventas (orden_id, fecha, total) VALUES (?, NOW(), 1)")) {
                bloqueo.setLong(1, id);
                bloqueo.executeUpdate();
                producer.send(new ProducerRecord<>(topico, Long.toString(id), json.writeValueAsString(venta)))
                        .get(10, TimeUnit.SECONDS);
                assertTrue(fallo.await(20, TimeUnit.SECONDS));
                assertFalse(ventas.existsById(id));
            } finally {
                conexion.rollback();
            }
            await().atMost(20, TimeUnit.SECONDS).until(() -> ventas.existsById(id));
            assertEquals(3000, ventas.findById(id).orElseThrow().getTotal());
        } finally {
            erroresKafka.setRetryListeners();
        }
    }
}
