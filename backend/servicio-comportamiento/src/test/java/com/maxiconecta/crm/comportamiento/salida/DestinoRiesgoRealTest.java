package com.maxiconecta.crm.comportamiento.salida;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.spring.pubsub.core.PubSubTemplate;
import com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherOperations;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class DestinoRiesgoRealTest {
    @Test
    void noSePermitePublicarPorAccidenteEnElEmuladorSiFaltaElDestinoReal() {
        var interno = mock(PubSubTemplate.class);
        assertThatThrownBy(() -> crear(interno, new StaticListableBeanFactory(), false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("RIESGO_SALIDA_PROYECTO");
        verifyNoInteractions(interno);
    }

    @Test
    void elPublicadorInternoSoloSeAceptaConLaOpcionExplicitaDePruebas() {
        assertThatNoException().isThrownBy(() -> crear(mock(PubSubTemplate.class), new StaticListableBeanFactory(), true));
    }

    @Test
    void unDestinoExternoPermiteArrancarSinHabilitarElPublicadorInterno() {
        var fabrica = new StaticListableBeanFactory();
        fabrica.addBean("externo", new DestinoRiesgoExterno(mock(PubSubPublisherOperations.class)));
        assertThatNoException().isThrownBy(() -> crear(mock(PubSubTemplate.class), fabrica, false));
    }

    private static PublicadorRiesgoPubSub crear(PubSubTemplate interno, StaticListableBeanFactory fabrica, boolean permitir) {
        return new PublicadorRiesgoPubSub(mock(JdbcTemplate.class), interno,
                fabrica.getBeanProvider(DestinoRiesgoExterno.class), new ObjectMapper(), mock(ContextoClienteRiesgo.class),
                mock(PlatformTransactionManager.class), "ucb-sis323-sub-b", 20, 10, 5, permitir);
    }
}
