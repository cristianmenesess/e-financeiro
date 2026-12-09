package com.efinanceiro.servico;

import com.efinanceiro.dominio.Categoria;
import com.efinanceiro.dominio.Orcamento;
import com.efinanceiro.dominio.TipoTransacao;
import com.efinanceiro.dominio.Usuario;
import com.efinanceiro.dto.requisicao.RequisicaoOrcamento;
import com.efinanceiro.dto.resposta.RespostaOrcamento;
import com.efinanceiro.excecao.DadosInvalidosException;
import com.efinanceiro.excecao.RecursoDuplicadoException;
import com.efinanceiro.excecao.RecursoNaoEncontradoException;
import com.efinanceiro.repositorio.RepositorioOrcamento;
import com.efinanceiro.repositorio.RepositorioTransacao;
import com.efinanceiro.repositorio.projecao.GastoPorCategoria;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;

/**
 * Orçamentos mensais por categoria de saída. O gasto do mês conta a própria categoria e as
 * subcategorias dela, pela data da transação (no cartão, o vencimento da fatura — o mesmo critério
 * dos gráficos do dashboard).
 */
@Service
@Transactional
public class ServicoOrcamento {

    private final RepositorioOrcamento repositorioOrcamento;
    private final RepositorioTransacao repositorioTransacao;
    private final BuscadorRecursosDoUsuario buscadorRecursosDoUsuario;
    private final Clock relogio;

    public ServicoOrcamento(RepositorioOrcamento repositorioOrcamento,
                            RepositorioTransacao repositorioTransacao,
                            BuscadorRecursosDoUsuario buscadorRecursosDoUsuario,
                            Clock relogio) {
        this.repositorioOrcamento = repositorioOrcamento;
        this.repositorioTransacao = repositorioTransacao;
        this.buscadorRecursosDoUsuario = buscadorRecursosDoUsuario;
        this.relogio = relogio;
    }

    /**
     * Lista os orçamentos do usuário com o gasto do mês informado, do mais consumido pro menos.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param mes Mês de referência (nulo = mês atual)
     * @return Orçamentos com limite, gasto e percentual
     */
    @Transactional(readOnly = true)
    public List<RespostaOrcamento> listarOrcamentos(String emailUsuario, YearMonth mes) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        YearMonth referencia = mes != null ? mes : YearMonth.now(relogio);
        List<GastoPorCategoria> gastos = repositorioTransacao.somarSaidasPorCategoria(usuario.getId(),
                referencia.atDay(1), referencia.atEndOfMonth());

        return repositorioOrcamento.findByUsuarioId(usuario.getId()).stream()
                .map(orcamento -> paraResposta(orcamento, gastoDaCategoria(orcamento.getCategoria().getId(), gastos)))
                .sorted(Comparator.comparingInt(RespostaOrcamento::percentual).reversed()
                        .thenComparing(RespostaOrcamento::nomeCategoria, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /**
     * Cria o orçamento de uma categoria de saída (um por categoria).
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param requisicao Categoria e limite
     * @return Orçamento criado, com o gasto do mês atual
     */
    public RespostaOrcamento criarOrcamento(String emailUsuario, RequisicaoOrcamento requisicao) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Categoria categoria = buscadorRecursosDoUsuario.buscarCategoria(requisicao.categoriaId(), usuario.getId());

        if (categoria.getTipo() != TipoTransacao.SAIDA) {
            throw new DadosInvalidosException("Orçamento só vale para categoria de saída");
        }

        if (repositorioOrcamento.existsByUsuarioIdAndCategoriaId(usuario.getId(), categoria.getId())) {
            throw new RecursoDuplicadoException("Esta categoria já tem orçamento");
        }

        Orcamento orcamento = new Orcamento();
        orcamento.setUsuario(usuario);
        orcamento.setCategoria(categoria);
        orcamento.setValorLimite(requisicao.valorLimite());
        repositorioOrcamento.save(orcamento);

        return paraRespostaDoMesAtual(orcamento, usuario.getId());
    }

    /**
     * Muda o limite de um orçamento (a categoria não muda).
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param id Id do orçamento
     * @param requisicao Novo limite
     * @return Orçamento atualizado, com o gasto do mês atual
     */
    public RespostaOrcamento atualizarOrcamento(String emailUsuario, Long id, RequisicaoOrcamento requisicao) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Orcamento orcamento = buscarOrcamentoDoUsuario(id, usuario.getId());

        orcamento.setValorLimite(requisicao.valorLimite());
        repositorioOrcamento.save(orcamento);

        return paraRespostaDoMesAtual(orcamento, usuario.getId());
    }

    /**
     * Exclui um orçamento.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param id Id do orçamento
     */
    public void excluirOrcamento(String emailUsuario, Long id) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        repositorioOrcamento.delete(buscarOrcamentoDoUsuario(id, usuario.getId()));
    }

    private Orcamento buscarOrcamentoDoUsuario(Long id, Long usuarioId) {
        return repositorioOrcamento.findByIdAndUsuarioId(id, usuarioId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Orçamento não encontrado"));
    }

    // A própria categoria mais as subcategorias dela
    private BigDecimal gastoDaCategoria(Long categoriaId, List<GastoPorCategoria> gastos) {
        return gastos.stream()
                .filter(gasto -> categoriaId.equals(gasto.categoriaId()) || categoriaId.equals(gasto.categoriaPaiId()))
                .map(GastoPorCategoria::total)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private RespostaOrcamento paraRespostaDoMesAtual(Orcamento orcamento, Long usuarioId) {
        YearMonth mes = YearMonth.now(relogio);
        List<GastoPorCategoria> gastos = repositorioTransacao.somarSaidasPorCategoria(usuarioId, mes.atDay(1), mes.atEndOfMonth());
        return paraResposta(orcamento, gastoDaCategoria(orcamento.getCategoria().getId(), gastos));
    }

    private RespostaOrcamento paraResposta(Orcamento orcamento, BigDecimal gasto) {
        int percentual = gasto.multiply(BigDecimal.valueOf(100))
                .divide(orcamento.getValorLimite(), 0, RoundingMode.HALF_UP)
                .intValue();

        return new RespostaOrcamento(orcamento.getId(), orcamento.getCategoria().getId(), orcamento.getCategoria().getNome(),
                orcamento.getValorLimite(), gasto, percentual);
    }
}
