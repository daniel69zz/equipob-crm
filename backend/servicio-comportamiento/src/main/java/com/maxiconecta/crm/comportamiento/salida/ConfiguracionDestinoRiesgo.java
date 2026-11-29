package com.maxiconecta.crm.comportamiento.salida;

import com.google.api.gax.core.FixedCredentialsProvider;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherTemplate;
import com.google.cloud.spring.pubsub.support.DefaultPublisherFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.List;

/** SCRUM-656: la salida externa nunca hereda el canal del emulador interno. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression("${comportamiento.salida-riesgo.enabled:false} and '${comportamiento.salida-riesgo.proyecto:}' != ''")
class ConfiguracionDestinoRiesgo {
    @Bean
    DestinoRiesgoExterno destinoRiesgoExterno(@Value("${comportamiento.salida-riesgo.proyecto}") String proyecto,
                                            @Value("${comportamiento.salida-riesgo.credenciales:}") String archivo)
            throws IOException {
        var fabrica = new DefaultPublisherFactory(() -> proyecto);
        fabrica.setCredentialsProvider(FixedCredentialsProvider.create(credenciales(archivo)));
        return new DestinoRiesgoExterno(new PubSubPublisherTemplate(fabrica));
    }

    static GoogleCredentials credenciales(String archivo) throws IOException {
        var alcance = List.of("https://www.googleapis.com/auth/pubsub");
        if (archivo.isBlank()) {
            return GoogleCredentials.getApplicationDefault().createScoped(alcance);
        }
        try (var entrada = new FileInputStream(archivo)) {
            return GoogleCredentials.fromStream(entrada).createScoped(alcance);
        }
    }
}
