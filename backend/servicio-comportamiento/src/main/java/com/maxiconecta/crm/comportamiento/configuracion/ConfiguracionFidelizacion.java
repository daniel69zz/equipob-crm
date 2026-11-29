package com.maxiconecta.crm.comportamiento.configuracion;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/** Contexto de fidelización para RIO-CRM-08; se consulta fuera del cálculo de riesgo. */
@Configuration
public class ConfiguracionFidelizacion {
    @Bean
    RestClient restClienteFidelizacion(RestClient.Builder builder,
                                      @Value("${crm.fidelizacion.url:http://localhost:8084}") String url,
                                      @Value("${crm.fidelizacion.tiempo-espera:2s}") Duration espera) {
        var solicitudes = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(espera).build());
        solicitudes.setReadTimeout(espera);
        return builder.baseUrl(url).requestFactory(solicitudes).build();
    }
}
