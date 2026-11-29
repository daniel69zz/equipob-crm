package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/** Cliente HTTP de servicio-interacciones, que da el tiempo de resolución (K7) del cálculo de KPIs (SCRUM-636). */
@Configuration
public class ConfiguracionInteracciones {

    @Bean
    @Qualifier("interacciones")
    RestClient restClienteInteracciones(RestClient.Builder builder,
                                        @Value("${crm.interacciones.url}") String url,
                                        @Value("${crm.interacciones.tiempo-espera}") Duration tiempoEspera) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(tiempoEspera).build();
        JdkClientHttpRequestFactory solicitudes = new JdkClientHttpRequestFactory(http);
        solicitudes.setReadTimeout(tiempoEspera);
        return builder.baseUrl(url).requestFactory(solicitudes).build();
    }
}
