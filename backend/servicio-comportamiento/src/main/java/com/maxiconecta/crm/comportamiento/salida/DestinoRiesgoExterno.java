package com.maxiconecta.crm.comportamiento.salida;

import com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherOperations;

/** Publicación real al curso, independiente del proyecto y emulador de los eventos internos. */
public record DestinoRiesgoExterno(PubSubPublisherOperations publicador) { }
