package com.snkrlab.reportes.service;

import com.snkrlab.reportes.dto.EventoVentaKafkaDTO;
import com.snkrlab.reportes.dto.ProductoVendidoDTO;
import com.snkrlab.reportes.dto.ResumenReporteDTO;
import com.snkrlab.reportes.dto.VentaDiariaDTO;
import com.snkrlab.reportes.model.DetalleVenta;
import com.snkrlab.reportes.model.EventoVentaKafka;
import com.snkrlab.reportes.model.Venta;
import com.snkrlab.reportes.kafka.DetalleVentaMensaje;
import com.snkrlab.reportes.kafka.VentaRegistradaMensaje;
import com.snkrlab.reportes.repository.VentaRepository;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Service
public class ReporteService {
    private static final ZoneId ZONA_CHILE = ZoneId.of("America/Santiago");

    private final VentaRepository ventaRepository;
    private final EntityManager entityManager;

    public ReporteService(VentaRepository ventaRepository, EntityManager entityManager) {
        this.ventaRepository = ventaRepository;
        this.entityManager = entityManager;
    }

    @Transactional
    public boolean registrarVenta(VentaRegistradaMensaje mensaje, String topico, int particion, long offset) {
        if (ventaRepository.existsById(mensaje.getOrdenId())) {
            return false;
        }

        Venta venta = new Venta();
        venta.setOrdenId(mensaje.getOrdenId());
        venta.setFecha(mensaje.getFecha());
        venta.setTotal(mensaje.getTotal());

        for (DetalleVentaMensaje item : mensaje.getItems()) {
            DetalleVenta detalle = new DetalleVenta();
            detalle.setProductoId(item.getProductoId());
            detalle.setNombreProducto(item.getNombreProducto());
            detalle.setCantidad(item.getCantidad());
            detalle.setPrecioUnitario(item.getPrecioUnitario());
            detalle.setSubtotal(item.getSubtotal());

            venta.getItems().add(detalle);
        }

        // La PK arbitra carreras de entrega. Un conflicto revierte y Kafka reentrega.
        entityManager.persist(venta);
        entityManager.persist(new EventoVentaKafka(venta, topico, particion, offset));
        return true;
    }

    @Transactional(readOnly = true)
    public List<EventoVentaKafkaDTO> obtenerEventosVentasKafka() {
        return entityManager.createQuery("""
                SELECT e FROM EventoVentaKafka e
                ORDER BY e.fechaProcesamiento DESC, e.ordenId DESC
                """, EventoVentaKafka.class)
                .setMaxResults(50)
                .getResultList()
                .stream()
                .map(evento -> new EventoVentaKafkaDTO(
                        evento.getFechaProcesamiento().toInstant(ZoneOffset.UTC),
                        evento.getOrdenId().toString(),
                        evento.getTotal(),
                        evento.getTopico(),
                        evento.getParticion(),
                        Long.toString(evento.getOffset())
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public ResumenReporteDTO obtenerResumen(
            LocalDate desde,
            LocalDate hasta) {

        List<Venta> ventas = buscarVentas(desde, hasta);

        long totalVentas = 0;
        long unidadesVendidas = 0;

        Map<LocalDate, VentaDiariaDTO> porDia = new TreeMap<>();
        Map<Long, ProductoVendidoDTO> porProducto = new HashMap<>();

        for (Venta venta : ventas) {
            totalVentas += venta.getTotal();

            LocalDate fecha = fechaEnChile(venta.getFecha()).toLocalDate();

            VentaDiariaDTO dia = porDia.computeIfAbsent(
                    fecha,
                    valor -> new VentaDiariaDTO(valor, 0, 0)
            );

            dia.setCantidadOrdenes(
                    dia.getCantidadOrdenes() + 1
            );
            dia.setTotal(
                    dia.getTotal() + venta.getTotal()
            );

            for (DetalleVenta item : venta.getItems()) {
                unidadesVendidas += item.getCantidad();

                ProductoVendidoDTO producto =
                        porProducto.computeIfAbsent(
                                item.getProductoId(),
                                id -> new ProductoVendidoDTO(
                                        id,
                                        item.getNombreProducto(),
                                        0,
                                        0
                                )
                        );

                producto.setNombreProducto(
                        item.getNombreProducto()
                );

                producto.setUnidadesVendidas(
                        producto.getUnidadesVendidas()
                                + item.getCantidad()
                );

                producto.setTotalVentas(
                        producto.getTotalVentas()
                                + item.getSubtotal()
                );
            }
        }

        List<ProductoVendidoDTO> productosMasVendidos =
                porProducto.values().stream()
                        .sorted(
                                Comparator.comparingLong(
                                                ProductoVendidoDTO::getUnidadesVendidas
                                        ).reversed()
                                        .thenComparing(
                                                ProductoVendidoDTO::getProductoId
                                        )
                        )
                        .limit(10)
                        .toList();

        return new ResumenReporteDTO(
                totalVentas,
                ventas.size(),
                unidadesVendidas,
                new ArrayList<>(porDia.values()),
                productosMasVendidos
        );
    }

    @Transactional(readOnly = true)
    public List<Venta> obtenerVentas(
            LocalDate desde,
            LocalDate hasta) {

        List<Venta> ventas =
                new ArrayList<>(buscarVentas(desde, hasta));

        ventas.sort(
                Comparator.comparing(Venta::getFecha).reversed()
                        .thenComparing(
                                Venta::getOrdenId,
                                Comparator.reverseOrder()
                        )
        );

        return ventas;
    }

    private List<Venta> buscarVentas(
            LocalDate desde,
            LocalDate hasta) {

        if (desde != null && hasta != null && desde.isAfter(hasta)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "La fecha desde no puede ser posterior a hasta."
            );
        }

        LocalDateTime inicio =
                desde != null ? inicioDiaUtc(desde) : null;

        LocalDateTime finExclusivo =
                hasta != null ? inicioDiaUtc(hasta.plusDays(1)) : null;

        return ventaRepository.buscarPorFechas(
                inicio,
                finExclusivo
        );
    }

    static ZonedDateTime fechaEnChile(LocalDateTime fechaUtc) {
        return fechaUtc.toInstant(ZoneOffset.UTC).atZone(ZONA_CHILE);
    }

    private LocalDateTime inicioDiaUtc(LocalDate fecha) {
        return fecha.atStartOfDay(ZONA_CHILE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
}
