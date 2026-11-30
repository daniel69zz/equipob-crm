package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Activa los procesos programados de servicio-segmentacion: el cálculo diario de KPIs (SCRUM-637) y el resumen semanal
 * por correo (SCRUM-747).
 */
@Configuration
@EnableScheduling
public class ConfiguracionProgramacion {
}
