package com.efinanceiro.servico;

import com.efinanceiro.repositorio.RepositorioUsuario;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Gera o link de redefinição de senha e manda por e-mail, fora da requisição. Rodar em segundo
 * plano deixa a resposta do "esqueci a senha" com o mesmo tempo com e-mail cadastrado ou não — antes,
 * a busca, a gravação do token e a chamada ao Resend só aconteciam quando o e-mail existia, e a
 * demora a mais entregava quais e-mails estão cadastrados.
 */
@Slf4j
@Service
public class ServicoRedefinicaoSenha {

    private final RepositorioUsuario repositorioUsuario;
    private final ServicoEmail servicoEmail;
    private final Clock relogio;
    private final String frontendUrl;

    public ServicoRedefinicaoSenha(RepositorioUsuario repositorioUsuario,
                                   ServicoEmail servicoEmail,
                                   Clock relogio,
                                   @Value("${app.frontend.url}") String frontendUrl) {
        this.repositorioUsuario = repositorioUsuario;
        this.servicoEmail = servicoEmail;
        this.relogio = relogio;
        this.frontendUrl = frontendUrl;
    }

    /**
     * Se o e-mail estiver cadastrado, gera um token de reset, salva só o hash dele (com expiração
     * de 1 hora) e envia o link por e-mail. Roda em segundo plano; falha no envio fica só no log.
     *
     * @param email E-mail já normalizado
     */
    @Async
    @Transactional
    public void enviarLinkRedefinicao(String email) {
        repositorioUsuario.findFirstByEmailIgnoreCaseOrderByIdAsc(email).ifPresent(usuario -> {
            String token = UUID.randomUUID().toString().replace("-", "");

            usuario.setTokenRedefinicaoHash(sha256(token));
            usuario.setTokenRedefinicaoExpiraEm(Instant.now(relogio).plus(1, ChronoUnit.HOURS));
            repositorioUsuario.save(usuario);

            String link = frontendUrl + "/redefinir-senha.html?token=" + token;

            try {
                servicoEmail.enviarEmailRedefinicaoSenha(usuario.getEmail(), usuario.getNome(), link);
            } catch (RestClientException e) {
                log.error("Falha ao enviar e-mail de redefinição de senha para o usuário {}", usuario.getId(), e);
            }
        });
    }

    /**
     * Hash SHA-256 do token de redefinição, em hexadecimal — o que vai pro banco no lugar do token.
     *
     * @param valor Token em texto
     * @return Hash em hexadecimal
     */
    static String sha256(String valor) {
        try {
            MessageDigest digestor = MessageDigest.getInstance("SHA-256");
            byte[] hash = digestor.digest(valor.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 indisponível", e);
        }
    }
}
