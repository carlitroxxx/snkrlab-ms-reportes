package com.snkrlab.reportes.service;

import com.snkrlab.reportes.model.DetalleVenta;
import com.snkrlab.reportes.model.Exportacion;
import com.snkrlab.reportes.model.Venta;
import com.snkrlab.reportes.repository.ExportacionRepository;
import com.snkrlab.reportes.repository.VentaRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReporteFechaTest {
    @ParameterizedTest
    @CsvSource({
        "2026-12-17T03:38:01.298405,2026-12-17,03,2026-12-17T00:38:01.298405-03:00",
        "2026-07-15T03:38:01,2026-07-14,04,2026-07-14T23:38:01-04:00"
    })
    void filtroAgrupacionYExportacionUsanElMismoDiaChileno(
            String fechaUtc, String diaLocal, int horaInicioUtc, String fechaCsv) {
        var repo = mock(VentaRepository.class);
        var reportes = new ReporteService(repo, mock(EntityManager.class));
        var dia = LocalDate.parse(diaLocal);
        var fecha = LocalDateTime.parse(fechaUtc);
        var desde = dia.atTime(horaInicioUtc, 0);
        var hastaExclusivo = desde.plusDays(1);
        var venta = new Venta();
        venta.setOrdenId(93L);
        venta.setFecha(fecha);
        venta.setTotal(4500);
        var detalle = new DetalleVenta();
        detalle.setProductoId(1L);
        detalle.setNombreProducto("Producto de prueba");
        detalle.setCantidad(1);
        detalle.setPrecioUnitario(4500);
        detalle.setSubtotal(4500);
        venta.setItems(List.of(detalle));
        when(repo.buscarPorFechas(desde, hastaExclusivo)).thenReturn(List.of(venta));

        var resumen = reportes.obtenerResumen(dia, dia);
        assertEquals(1, resumen.getCantidadOrdenes());
        assertEquals(dia, resumen.getVentasPorDia().getFirst().getFecha());

        var exportaciones = mock(ExportacionRepository.class);
        var exportacion = new Exportacion();
        exportacion.setTipo(Exportacion.Tipo.VENTAS);
        exportacion.setId("prueba");
        exportacion.setEstado(Exportacion.Estado.PENDIENTE);
        exportacion.setDesde(dia);
        exportacion.setHasta(dia);
        when(exportaciones.buscarParaActualizar("prueba")).thenReturn(Optional.of(exportacion));
        new ExportacionService(exportaciones, reportes).generar("prueba");
        assertEquals(Exportacion.Estado.LISTO, exportacion.getEstado());
        assertTrue(exportacion.getContenido().contains(fechaCsv));
        assertEquals(fecha, venta.getFecha());
        verify(repo, times(2)).buscarPorFechas(desde, hastaExclusivo);
    }
}
