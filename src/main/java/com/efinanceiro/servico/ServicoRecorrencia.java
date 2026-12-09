package com.efinanceiro.servico;

import com.efinanceiro.dominio.AlcanceEdicao;
import com.efinanceiro.dominio.Cartao;
import com.efinanceiro.dominio.Categoria;
import com.efinanceiro.dominio.Conta;
import com.efinanceiro.dominio.Recorrencia;
import com.efinanceiro.dominio.TipoTransacao;
import com.efinanceiro.dominio.Transacao;
import com.efinanceiro.dominio.Usuario;
import com.efinanceiro.dto.requisicao.RequisicaoRecorrencia;
import com.efinanceiro.dto.resposta.RespostaRecorrencia;
import com.efinanceiro.excecao.DadosInvalidosException;
import com.efinanceiro.excecao.RecursoNaoEncontradoException;
import com.efinanceiro.repositorio.RepositorioRecorrencia;
import com.efinanceiro.repositorio.RepositorioTransacao;
import com.efinanceiro.repositorio.projecao.ParcelasPorRecorrencia;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Transactional
public class ServicoRecorrencia {

    private final RepositorioRecorrencia repositorioRecorrencia;
    private final RepositorioTransacao repositorioTransacao;
    private final BuscadorRecursosDoUsuario buscadorRecursosDoUsuario;
    private final Clock relogio;

    public ServicoRecorrencia(RepositorioRecorrencia repositorioRecorrencia,
                               RepositorioTransacao repositorioTransacao,
                               BuscadorRecursosDoUsuario buscadorRecursosDoUsuario,
                               Clock relogio) {
        this.repositorioRecorrencia = repositorioRecorrencia;
        this.repositorioTransacao = repositorioTransacao;
        this.buscadorRecursosDoUsuario = buscadorRecursosDoUsuario;
        this.relogio = relogio;
    }

    /**
     * Lista as recorrências do usuário autenticado, cada uma com a quantidade de parcelas
     * futuras (depois de hoje) ainda restantes. As contagens de todas as recorrências saem de uma
     * única consulta agregada.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @return Lista de recorrências do usuário
     */
    @Transactional(readOnly = true)
    public List<RespostaRecorrencia> listarRecorrencias(String emailUsuario) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);

        Map<Long, Long> restantesPorRecorrencia = repositorioTransacao
                .contarParcelasFuturasPorRecorrencia(usuario.getId(), LocalDate.now(relogio))
                .stream()
                .collect(Collectors.toMap(ParcelasPorRecorrencia::recorrenciaId, ParcelasPorRecorrencia::quantidade));

        return repositorioRecorrencia.findByUsuarioId(usuario.getId()).stream()
                .map(recorrencia -> paraResposta(recorrencia, restantesPorRecorrencia.getOrDefault(recorrencia.getId(), 0L)))
                .toList();
    }

    /**
     * Cria uma nova recorrência para o usuário autenticado e já gera todas as transações
     * (uma por mês, a partir da data de início), cada uma com o seu número de parcela gravado. Com
     * cartão, a data de início é a da compra e cada parcela cai no vencimento de uma fatura.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param requisicao Dados da recorrência
     * @return Recorrência criada
     */
    public RespostaRecorrencia criarRecorrencia(String emailUsuario, RequisicaoRecorrencia requisicao) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Conta conta = buscadorRecursosDoUsuario.buscarConta(requisicao.contaId(), usuario.getId());
        Cartao cartao = buscadorRecursosDoUsuario.buscarCartaoOpcional(requisicao.cartaoId(), usuario.getId());
        LocalDate dataInicio = requisicao.dataInicio() != null ? requisicao.dataInicio() : LocalDate.now(relogio);

        Categoria categoria = buscadorRecursosDoUsuario.buscarCategoria(requisicao.categoriaId(), usuario.getId());

        if (categoria.getTipo() != requisicao.tipo()) {
            throw new DadosInvalidosException("A categoria não é do mesmo tipo da movimentação");
        }

        Recorrencia recorrencia = gerarRecorrencia(usuario, conta, cartao, categoria, requisicao.descricao(), requisicao.valor(),
                requisicao.tipo(), requisicao.totalParcelas(), dataInicio);

        return paraResposta(recorrencia, contarParcelasRestantes(recorrencia));
    }

    /**
     * Cria uma recorrência com todas as parcelas mensais a partir da data de início. Quem chama já
     * validou os dados e resolveu conta, cartão e categoria.
     *
     * @param usuario Dono da recorrência
     * @param conta Conta das parcelas
     * @param cartao Cartão das parcelas, ou null
     * @param categoria Categoria (do mesmo tipo)
     * @param descricao Descrição
     * @param valor Valor de cada parcela
     * @param tipo Entrada ou saída
     * @param totalParcelas Quantidade de parcelas
     * @param dataInicio Data da primeira parcela; com cartão, a data da compra (cada parcela cai no
     *                   vencimento de uma fatura, a partir da fatura da compra)
     * @return Recorrência criada
     */
    public Recorrencia gerarRecorrencia(Usuario usuario, Conta conta, Cartao cartao, Categoria categoria, String descricao,
                                        BigDecimal valor, TipoTransacao tipo, int totalParcelas, LocalDate dataInicio) {
        Recorrencia recorrencia = new Recorrencia();
        recorrencia.setUsuario(usuario);
        recorrencia.setDescricao(descricao);
        recorrencia.setValor(valor);
        recorrencia.setTipo(tipo);
        recorrencia.setCategoria(categoria);
        recorrencia.setConta(conta);
        recorrencia.setCartao(cartao);
        recorrencia.setTotalParcelas(totalParcelas);
        recorrencia.setDataInicio(dataInicio);
        repositorioRecorrencia.save(recorrencia);

        gerarParcelas(recorrencia, 1);
        return recorrencia;
    }

    /**
     * Edita qualquer dado de uma recorrência. Com alcance FUTURAS (padrão), as parcelas até hoje
     * ficam como estão e as seguintes são refeitas com os dados novos, continuando a numeração;
     * com TODAS, todas as parcelas são refeitas; com A_PARTIR_DA_PARCELA, as anteriores à parcela
     * informada ficam e dela em diante são refeitas. O total de parcelas não pode ficar menor que as
     * parcelas mantidas.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param id Id da recorrência
     * @param requisicao Novos dados e o alcance da edição
     * @return Recorrência atualizada
     */
    public RespostaRecorrencia atualizarRecorrencia(String emailUsuario, Long id, RequisicaoRecorrencia requisicao) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Recorrencia recorrencia = repositorioRecorrencia.findByIdAndUsuarioId(id, usuario.getId())
                .orElseThrow(() -> new RecursoNaoEncontradoException("Recorrência não encontrada"));

        Categoria categoria = buscadorRecursosDoUsuario.buscarCategoria(requisicao.categoriaId(), usuario.getId());

        if (categoria.getTipo() != requisicao.tipo()) {
            throw new DadosInvalidosException("A categoria não é do mesmo tipo da movimentação");
        }

        // Mantidas = parcelas cujo vencimento pelo cronograma atual já chegou. Decidir pela data de
        // cada parcela falhava quando o usuário tinha mudado a data de uma delas na mão
        int ultimaMantida = ultimaParcelaMantida(recorrencia, requisicao);
        List<Transacao> parcelas = repositorioTransacao.findByRecorrenciaId(recorrencia.getId());
        List<Transacao> refeitas = parcelas.stream()
                .filter(parcela -> parcela.getNumeroParcela() == null || parcela.getNumeroParcela() > ultimaMantida)
                .toList();

        if (requisicao.totalParcelas() < ultimaMantida) {
            throw new DadosInvalidosException("Já passaram " + ultimaMantida + " parcelas; o total não pode ser menor que isso");
        }

        repositorioTransacao.deleteAll(refeitas);

        recorrencia.setDescricao(requisicao.descricao());
        recorrencia.setValor(requisicao.valor());
        recorrencia.setTipo(requisicao.tipo());
        recorrencia.setCategoria(categoria);
        recorrencia.setConta(buscadorRecursosDoUsuario.buscarConta(requisicao.contaId(), usuario.getId()));
        recorrencia.setCartao(buscadorRecursosDoUsuario.buscarCartaoOpcional(requisicao.cartaoId(), usuario.getId()));
        recorrencia.setTotalParcelas(requisicao.totalParcelas());

        if (requisicao.dataInicio() != null) {
            recorrencia.setDataInicio(requisicao.dataInicio());
        }

        repositorioRecorrencia.save(recorrencia);
        gerarParcelas(recorrencia, ultimaMantida + 1);

        return paraResposta(recorrencia, contarParcelasRestantes(recorrencia));
    }

    // TODAS refaz tudo; A_PARTIR_DA_PARCELA mantém as anteriores à informada; FUTURAS (padrão) mantém as já ocorridas
    private int ultimaParcelaMantida(Recorrencia recorrencia, RequisicaoRecorrencia requisicao) {
        AlcanceEdicao alcance = requisicao.alcance() != null ? requisicao.alcance() : AlcanceEdicao.FUTURAS;

        return switch (alcance) {
            case TODAS -> 0;
            case A_PARTIR_DA_PARCELA -> validarParcela(recorrencia, requisicao.parcelaInicial()) - 1;
            case FUTURAS -> ultimaParcelaOcorrida(recorrencia);
        };
    }

    private int validarParcela(Recorrencia recorrencia, Integer parcela) {
        if (parcela == null) {
            throw new DadosInvalidosException("Informe a partir de qual parcela");
        }

        if (parcela > recorrencia.getTotalParcelas()) {
            throw new DadosInvalidosException("A recorrência tem só " + recorrencia.getTotalParcelas() + " parcelas");
        }

        return parcela;
    }

    // Última parcela cujo vencimento pelo cronograma (data de início + cartão) é hoje ou antes; 0 se nenhuma
    private int ultimaParcelaOcorrida(Recorrencia recorrencia) {
        LocalDate hoje = LocalDate.now(relogio);
        int ultima = 0;

        for (int numero = 1; numero <= recorrencia.getTotalParcelas(); numero++) {
            if (dataDaParcela(recorrencia, numero).isAfter(hoje)) {
                break;
            }

            ultima = numero;
        }

        return ultima;
    }

    private LocalDate dataDaParcela(Recorrencia recorrencia, int numero) {
        return recorrencia.getCartao() != null
                ? CalculadoraFatura.vencimentoDaParcela(recorrencia.getCartao(), recorrencia.getDataInicio(), numero)
                : recorrencia.getDataInicio().plusMonths(numero - 1L);
    }

    // Gera as parcelas da recorrência a partir do número informado até o total
    private void gerarParcelas(Recorrencia recorrencia, int primeiraParcela) {
        List<Transacao> parcelas = new ArrayList<>();

        for (int numero = primeiraParcela; numero <= recorrencia.getTotalParcelas(); numero++) {
            Transacao transacao = new Transacao();
            transacao.setUsuario(recorrencia.getUsuario());
            transacao.setDescricao(recorrencia.getDescricao());
            transacao.setValor(recorrencia.getValor());
            transacao.setTipo(recorrencia.getTipo());
            transacao.setCategoria(recorrencia.getCategoria());
            transacao.setConta(recorrencia.getConta());
            transacao.setCartao(recorrencia.getCartao());
            transacao.setRecorrencia(recorrencia);
            transacao.setNumeroParcela(numero);

            if (recorrencia.getCartao() != null) {
                CalculadoraFatura.aplicarData(transacao, recorrencia.getDataInicio());
            } else {
                transacao.setDataTransacao(recorrencia.getDataInicio().plusMonths(numero - 1L));
            }

            parcelas.add(transacao);
        }

        repositorioTransacao.saveAll(parcelas);
    }

    /**
     * Exclui uma recorrência junto com todas as parcelas geradas por ela, passadas e futuras. Com
     * uma parcela informada (maior que 1), apaga só dela em diante e a recorrência passa a ter as
     * parcelas anteriores como total.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param id Id da recorrência
     * @param aPartirDaParcela Primeira parcela apagada, ou nulo pra apagar tudo
     */
    public void excluirRecorrencia(String emailUsuario, Long id, Integer aPartirDaParcela) {
        Recorrencia recorrencia = buscarRecorrenciaDoUsuario(emailUsuario, id);

        // "Esta e as próximas": apaga da parcela em diante e a recorrência passa a terminar antes dela
        if (aPartirDaParcela != null && aPartirDaParcela > 1) {
            int parcela = validarParcela(recorrencia, aPartirDaParcela);

            repositorioTransacao.apagarParcelasAPartirDe(recorrencia.getId(), parcela);
            recorrencia.setTotalParcelas(parcela - 1);
            repositorioRecorrencia.save(recorrencia);
            return;
        }

        repositorioTransacao.deleteByRecorrenciaId(recorrencia.getId());
        repositorioRecorrencia.delete(recorrencia);
    }

    private Recorrencia buscarRecorrenciaDoUsuario(String emailUsuario, Long id) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);

        return repositorioRecorrencia.findByIdAndUsuarioId(id, usuario.getId())
                .orElseThrow(() -> new RecursoNaoEncontradoException("Recorrência não encontrada"));
    }

    private long contarParcelasRestantes(Recorrencia recorrencia) {
        return repositorioTransacao.countByRecorrenciaIdAndDataTransacaoGreaterThan(recorrencia.getId(), LocalDate.now(relogio));
    }

    private RespostaRecorrencia paraResposta(Recorrencia recorrencia, long parcelasRestantes) {
        Cartao cartao = recorrencia.getCartao();

        return new RespostaRecorrencia(
                recorrencia.getId(),
                recorrencia.getDescricao(),
                recorrencia.getValor(),
                recorrencia.getTipo(),
                recorrencia.getCategoria().getId(),
                recorrencia.getCategoria().getNome(),
                recorrencia.getConta().getId(),
                recorrencia.getConta().getNome(),
                cartao != null ? cartao.getId() : null,
                cartao != null ? cartao.getNome() : null,
                recorrencia.getTotalParcelas(),
                (int) parcelasRestantes,
                recorrencia.getDataInicio()
        );
    }
}
