package com.efinanceiro.configuracao;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * Liga os métodos @Async (envio do e-mail de redefinição de senha fora da requisição). Os testes
 * desligam (app.assincrono.habilitado=false) e aí o @Async roda na própria thread, o que deixa
 * conferir o envio logo depois da chamada.
 */
@Configuration
@EnableAsync
@ConditionalOnProperty(name = "app.assincrono.habilitado", havingValue = "true", matchIfMissing = true)
public class ConfiguracaoAssincrona {
}
