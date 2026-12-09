package com.efinanceiro.servico;

import com.efinanceiro.dominio.Conta;
import com.efinanceiro.dominio.Usuario;
import com.efinanceiro.dto.requisicao.RequisicaoCadastro;
import com.efinanceiro.dto.requisicao.RequisicaoEsqueciSenha;
import com.efinanceiro.dto.requisicao.RequisicaoLogin;
import com.efinanceiro.dto.requisicao.RequisicaoRedefinirSenha;
import com.efinanceiro.dto.resposta.RespostaAutenticacao;
import com.efinanceiro.excecao.CredenciaisInvalidasException;
import com.efinanceiro.excecao.EmailJaCadastradoException;
import com.efinanceiro.excecao.TokenInvalidoOuExpiradoException;
import com.efinanceiro.repositorio.RepositorioConta;
import com.efinanceiro.repositorio.RepositorioUsuario;
import com.efinanceiro.seguranca.ServicoJwt;
import com.efinanceiro.servico.ServicoLimiteRequisicoes.Regra;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Slf4j
@Service
public class ServicoAutenticacao {

    private final RepositorioUsuario repositorioUsuario;
    private final PasswordEncoder codificadorDeSenha;
    private final ServicoJwt servicoJwt;
    private final ServicoRedefinicaoSenha servicoRedefinicaoSenha;
    private final RepositorioConta repositorioConta;
    private final ServicoLimiteRequisicoes servicoLimiteRequisicoes;
    private final ServicoAssinatura servicoAssinatura;
    private final Clock relogio;

    public ServicoAutenticacao(RepositorioUsuario repositorioUsuario,
                                PasswordEncoder codificadorDeSenha,
                                ServicoJwt servicoJwt,
                                ServicoRedefinicaoSenha servicoRedefinicaoSenha,
                                RepositorioConta repositorioConta,
                                ServicoLimiteRequisicoes servicoLimiteRequisicoes,
                                ServicoAssinatura servicoAssinatura,
                                Clock relogio) {
        this.repositorioUsuario = repositorioUsuario;
        this.codificadorDeSenha = codificadorDeSenha;
        this.servicoJwt = servicoJwt;
        this.servicoRedefinicaoSenha = servicoRedefinicaoSenha;
        this.repositorioConta = repositorioConta;
        this.servicoLimiteRequisicoes = servicoLimiteRequisicoes;
        this.servicoAssinatura = servicoAssinatura;
        this.relogio = relogio;
    }

    /**
     * Cadastra um novo usuário, criptografando a senha antes de salvar, e já retorna um token de acesso.
     * O e-mail é gravado normalizado (sem espaços, minúsculo).
     *
     * @param requisicao Dados de cadastro (nome, e-mail e senha em texto puro)
     * @param ipCliente IP de quem fez a requisição, usado no limite de tentativas
     * @return Token JWT e dados básicos do usuário recém-criado
     */
    @Transactional
    public RespostaAutenticacao cadastrar(RequisicaoCadastro requisicao, String ipCliente) {
        servicoLimiteRequisicoes.consumir(Regra.CADASTRO_POR_IP, ipCliente);

        String email = NormalizadorEmail.normalizar(requisicao.email());

        if (repositorioUsuario.existsByEmailIgnoreCase(email)) {
            throw new EmailJaCadastradoException("Já existe um usuário cadastrado com esse e-mail");
        }

        Usuario usuario = new Usuario();
        usuario.setNome(requisicao.nome().trim());
        usuario.setEmail(email);
        usuario.setSenhaHash(codificadorDeSenha.encode(requisicao.senha()));
        // Sem isso, um token antigo de um e-mail liberado por outra conta (troca ou exclusão)
        // seria aceito aqui: senhaAlteradaEm nulo não rejeita nada no filtro JWT
        usuario.setSenhaAlteradaEm(Instant.now(relogio));

        repositorioUsuario.save(usuario);
        criarContaPadrao(usuario);
        servicoLimiteRequisicoes.registrarIpConhecido(email, ipCliente);

        String token = servicoJwt.gerarToken(usuario.getEmail());
        return new RespostaAutenticacao(token, usuario.getNome(), usuario.getEmail(), usuario.getFotoUrl());
    }

    /**
     * Autentica um usuário existente e gera um novo token de acesso. O e-mail é comparado sem
     * diferenciar maiúsculas/minúsculas.
     *
     * @param requisicao Credenciais de login (e-mail e senha)
     * @param ipCliente IP de quem fez a requisição, usado no limite de tentativas
     * @return Token JWT e dados básicos do usuário autenticado
     */
    public RespostaAutenticacao login(RequisicaoLogin requisicao, String ipCliente) {
        String email = NormalizadorEmail.normalizar(requisicao.email());

        String emailEIp = email + "|" + ipCliente;
        boolean ipConhecido = servicoLimiteRequisicoes.ipConhecido(email, ipCliente);

        servicoLimiteRequisicoes.consumir(Regra.LOGIN_POR_IP, ipCliente);
        servicoLimiteRequisicoes.conferir(Regra.LOGIN_FALHAS_POR_EMAIL_E_IP, emailEIp);

        // O limite somando todos os IPs não vale pra quem já entrou daqui: assim, chutar a senha de
        // outra pessoa não tranca o login dela
        if (!ipConhecido) {
            servicoLimiteRequisicoes.conferir(Regra.LOGIN_FALHAS_POR_EMAIL, email);
        }

        Usuario usuario = repositorioUsuario.findFirstByEmailIgnoreCaseOrderByIdAsc(email).orElse(null);

        if (usuario == null || !codificadorDeSenha.matches(requisicao.senha(), usuario.getSenhaHash())) {
            servicoLimiteRequisicoes.registrarFalha(Regra.LOGIN_FALHAS_POR_EMAIL_E_IP, emailEIp);
            servicoLimiteRequisicoes.registrarFalha(Regra.LOGIN_FALHAS_POR_EMAIL, email);
            throw new CredenciaisInvalidasException("E-mail ou senha inválidos");
        }

        servicoLimiteRequisicoes.registrarIpConhecido(email, ipCliente);
        lancarProximasCobrancas(usuario);

        String token = servicoJwt.gerarToken(usuario.getEmail());
        return new RespostaAutenticacao(token, usuario.getNome(), usuario.getEmail(), usuario.getFotoUrl());
    }

    /**
     * Solicita a redefinição de senha. Aplica o limite de tentativas e passa o resto (buscar o
     * usuário, gerar o token e mandar o e-mail) pra segundo plano: a resposta sai igual, no mesmo
     * tempo, com o e-mail cadastrado ou não, e mesmo se o envio falhar.
     *
     * @param requisicao E-mail do usuário que esqueceu a senha
     * @param ipCliente IP de quem fez a requisição, usado no limite de tentativas
     */
    public void esqueciSenha(RequisicaoEsqueciSenha requisicao, String ipCliente) {
        String email = NormalizadorEmail.normalizar(requisicao.email());

        servicoLimiteRequisicoes.consumir(Regra.ESQUECI_SENHA_POR_IP, ipCliente);
        servicoLimiteRequisicoes.consumir(Regra.ESQUECI_SENHA_POR_EMAIL, email);

        servicoRedefinicaoSenha.enviarLinkRedefinicao(email);
    }

    /**
     * Redefine a senha do usuário a partir de um token de reset válido e ainda não expirado.
     * O token é invalidado após o uso (uso único) e todos os tokens de acesso (JWT) emitidos antes
     * da troca deixam de valer.
     *
     * @param requisicao Token recebido por e-mail e a nova senha
     * @param ipCliente IP de quem fez a requisição, usado no limite de tentativas
     */
    @Transactional
    public void redefinirSenha(RequisicaoRedefinirSenha requisicao, String ipCliente) {
        servicoLimiteRequisicoes.consumir(Regra.REDEFINIR_SENHA_POR_IP, ipCliente);

        String hash = ServicoRedefinicaoSenha.sha256(requisicao.token());
        Instant agora = Instant.now(relogio);

        Usuario usuario = repositorioUsuario.findByTokenRedefinicaoHash(hash)
                .filter(u -> u.getTokenRedefinicaoExpiraEm() != null
                        && u.getTokenRedefinicaoExpiraEm().isAfter(agora))
                .orElseThrow(() -> new TokenInvalidoOuExpiradoException("Link de redefinição inválido ou expirado"));

        usuario.setSenhaHash(codificadorDeSenha.encode(requisicao.novaSenha()));
        usuario.setSenhaAlteradaEm(agora);
        usuario.setTokenRedefinicaoHash(null);
        usuario.setTokenRedefinicaoExpiraEm(null);
        repositorioUsuario.save(usuario);
    }

    // Falha aqui não impede o login: a tarefa agendada lança as cobranças depois
    private void lancarProximasCobrancas(Usuario usuario) {
        try {
            servicoAssinatura.lancarProximasCobrancas(usuario);
        } catch (RuntimeException e) {
            log.warn("Não foi possível lançar as próximas cobranças das assinaturas do usuário {}", usuario.getId(), e);
        }
    }

    private void criarContaPadrao(Usuario usuario) {
        Conta conta = new Conta();
        conta.setUsuario(usuario);
        conta.setNome("Pessoal");
        conta.setCorFundo("#E1F5EE");
        conta.setCorTexto("#0F6E56");

        repositorioConta.save(conta);
    }
}
