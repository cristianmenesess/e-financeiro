package com.efinanceiro.servico;

import com.efinanceiro.dominio.Cartao;
import com.efinanceiro.dominio.Conta;
import com.efinanceiro.dominio.FaturaPaga;
import com.efinanceiro.dominio.SituacaoFatura;
import com.efinanceiro.dominio.TipoTransacao;
import com.efinanceiro.dominio.Usuario;
import com.efinanceiro.dto.requisicao.RequisicaoPagamentoFatura;
import com.efinanceiro.dto.resposta.RespostaFatura;
import com.efinanceiro.dto.resposta.RespostaPagamentoFatura;
import com.efinanceiro.excecao.RecursoNaoEncontradoException;
import com.efinanceiro.excecao.RegraDeNegocioException;
import com.efinanceiro.repositorio.RepositorioFaturaPaga;
import com.efinanceiro.repositorio.RepositorioTransacao;
import com.efinanceiro.repositorio.projecao.TotalPorDia;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Faturas do cartão e o pagamento delas. Compra no cartão só desconta do saldo quando a fatura em
 * que ela cai é paga; a conta escolhida no pagamento é a que tem o saldo descontado.
 */
@Service
@Transactional
public class ServicoFatura {

    private final RepositorioFaturaPaga repositorioFaturaPaga;
    private final RepositorioTransacao repositorioTransacao;
    private final BuscadorRecursosDoUsuario buscadorRecursosDoUsuario;
    private final Clock relogio;

    public ServicoFatura(RepositorioFaturaPaga repositorioFaturaPaga,
                         RepositorioTransacao repositorioTransacao,
                         BuscadorRecursosDoUsuario buscadorRecursosDoUsuario,
                         Clock relogio) {
        this.repositorioFaturaPaga = repositorioFaturaPaga;
        this.repositorioTransacao = repositorioTransacao;
        this.buscadorRecursosDoUsuario = buscadorRecursosDoUsuario;
        this.relogio = relogio;
    }

    /**
     * Lista as faturas de um cartão, da mais antiga pra mais nova: todas que têm compra, mais a
     * atual mesmo vazia. Cada uma com o total, a situação e o pagamento, se houver.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param cartaoId Id do cartão
     * @return Faturas do cartão ordenadas pelo vencimento
     */
    @Transactional(readOnly = true)
    public List<RespostaFatura> listarFaturas(String emailUsuario, Long cartaoId) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Cartao cartao = buscadorRecursosDoUsuario.buscarCartao(cartaoId, usuario.getId());

        LocalDate vencimentoAtual = CalculadoraFatura.vencimentoDaParcela(cartao, LocalDate.now(relogio), 1);
        Map<LocalDate, BigDecimal> totais = totaisPorVencimento(cartao.getId());
        totais.putIfAbsent(vencimentoAtual, BigDecimal.ZERO);

        Map<LocalDate, FaturaPaga> pagas = repositorioFaturaPaga.findByCartaoId(cartao.getId()).stream()
                .collect(Collectors.toMap(FaturaPaga::getVencimento, Function.identity()));

        return totais.entrySet().stream()
                .map(fatura -> paraResposta(fatura.getKey(), fatura.getValue(), pagas.get(fatura.getKey()), vencimentoAtual))
                .toList();
    }

    /**
     * Marca uma fatura fechada como paga, com a conta de onde saiu o pagamento. A partir daí as
     * compras dela descontam do saldo dessa conta. O valor pago guardado é o total da fatura agora.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param cartaoId Id do cartão
     * @param vencimento Vencimento da fatura
     * @param requisicao Conta e data do pagamento
     * @return Fatura atualizada
     */
    public RespostaFatura pagarFatura(String emailUsuario, Long cartaoId, LocalDate vencimento,
                                      RequisicaoPagamentoFatura requisicao) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Cartao cartao = buscadorRecursosDoUsuario.buscarCartao(cartaoId, usuario.getId());
        Conta conta = buscadorRecursosDoUsuario.buscarConta(requisicao.contaId(), usuario.getId());
        LocalDate hoje = LocalDate.now(relogio);
        LocalDate vencimentoAtual = CalculadoraFatura.vencimentoDaParcela(cartao, hoje, 1);

        if (!vencimento.isBefore(vencimentoAtual)) {
            throw new RegraDeNegocioException("Só dá pra pagar fatura que já fechou");
        }

        if (repositorioFaturaPaga.findByCartaoIdAndVencimento(cartao.getId(), vencimento).isPresent()) {
            throw new RegraDeNegocioException("Esta fatura já está paga");
        }

        BigDecimal total = totaisPorVencimento(cartao.getId()).getOrDefault(vencimento, BigDecimal.ZERO);

        if (total.signum() <= 0) {
            throw new RegraDeNegocioException("Esta fatura não tem valor a pagar");
        }

        FaturaPaga faturaPaga = new FaturaPaga();
        faturaPaga.setUsuario(usuario);
        faturaPaga.setCartao(cartao);
        faturaPaga.setVencimento(vencimento);
        faturaPaga.setConta(conta);
        faturaPaga.setValorPago(total);
        faturaPaga.setPagoEm(requisicao.dataPagamento() != null ? requisicao.dataPagamento() : hoje);
        repositorioFaturaPaga.save(faturaPaga);

        return paraResposta(vencimento, total, faturaPaga, vencimentoAtual);
    }

    /**
     * Desfaz o pagamento de uma fatura: as compras dela deixam de descontar do saldo até ela ser
     * paga de novo.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param cartaoId Id do cartão
     * @param vencimento Vencimento da fatura
     */
    public void desfazerPagamento(String emailUsuario, Long cartaoId, LocalDate vencimento) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Cartao cartao = buscadorRecursosDoUsuario.buscarCartao(cartaoId, usuario.getId());

        FaturaPaga faturaPaga = repositorioFaturaPaga.findByCartaoIdAndVencimento(cartao.getId(), vencimento)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Esta fatura não está paga"));

        repositorioFaturaPaga.delete(faturaPaga);
    }

    /**
     * Lista os pagamentos de fatura feitos num período, pra aparecerem no extrato da conta que pagou.
     * Não são lançamentos: o saldo já conta as compras da fatura paga, então eles não entram em
     * totais nem gráficos.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param inicio Data inicial (inclusive)
     * @param fim Data final (inclusive)
     * @param contaId Conta do pagamento, ou nulo pra todas
     * @return Pagamentos do período, do mais recente pro mais antigo
     */
    @Transactional(readOnly = true)
    public List<RespostaPagamentoFatura> listarPagamentos(String emailUsuario, LocalDate inicio, LocalDate fim, Long contaId) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);

        List<FaturaPaga> pagamentos = contaId == null
                ? repositorioFaturaPaga.findByUsuarioIdAndContaIsNotNullAndPagoEmBetweenOrderByPagoEmDesc(usuario.getId(), inicio, fim)
                : repositorioFaturaPaga.findByUsuarioIdAndContaIdAndPagoEmBetweenOrderByPagoEmDesc(usuario.getId(), contaId, inicio, fim);

        return pagamentos.stream()
                .map(pagamento -> new RespostaPagamentoFatura(pagamento.getCartao().getId(), pagamento.getCartao().getNome(),
                        pagamento.getVencimento(), pagamento.getValorPago(), pagamento.getPagoEm(),
                        pagamento.getConta().getId(), pagamento.getConta().getNome()))
                .toList();
    }

    // Total de cada fatura do cartão (saídas menos estornos), ordenado pelo vencimento
    private Map<LocalDate, BigDecimal> totaisPorVencimento(Long cartaoId) {
        Map<LocalDate, BigDecimal> totais = new TreeMap<>();

        for (TotalPorDia total : repositorioTransacao.somarPorVencimentoDoCartao(cartaoId)) {
            BigDecimal valor = total.tipo() == TipoTransacao.SAIDA ? total.total() : total.total().negate();
            totais.merge(total.data(), valor, BigDecimal::add);
        }

        return totais;
    }

    private SituacaoFatura situacao(LocalDate vencimento, BigDecimal total, FaturaPaga faturaPaga, LocalDate vencimentoAtual) {
        if (faturaPaga != null) {
            return SituacaoFatura.PAGA;
        }

        if (vencimento.equals(vencimentoAtual)) {
            return SituacaoFatura.ABERTA;
        }

        if (vencimento.isAfter(vencimentoAtual)) {
            return SituacaoFatura.FUTURA;
        }

        if (total.signum() <= 0) {
            return SituacaoFatura.SEM_VALOR;
        }

        return vencimento.isBefore(LocalDate.now(relogio)) ? SituacaoFatura.ATRASADA : SituacaoFatura.FECHADA;
    }

    private RespostaFatura paraResposta(LocalDate vencimento, BigDecimal total, FaturaPaga faturaPaga, LocalDate vencimentoAtual) {
        Conta conta = faturaPaga != null ? faturaPaga.getConta() : null;

        return new RespostaFatura(
                vencimento,
                total,
                situacao(vencimento, total, faturaPaga, vencimentoAtual),
                faturaPaga != null ? faturaPaga.getValorPago() : null,
                faturaPaga != null ? faturaPaga.getPagoEm() : null,
                conta != null ? conta.getId() : null,
                conta != null ? conta.getNome() : null
        );
    }
}
