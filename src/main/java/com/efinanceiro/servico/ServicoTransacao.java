package com.efinanceiro.servico;

import com.efinanceiro.dominio.Cartao;
import com.efinanceiro.dominio.Categoria;
import com.efinanceiro.dominio.Conta;
import com.efinanceiro.dominio.Recorrencia;
import com.efinanceiro.dominio.TipoTransacao;
import com.efinanceiro.dominio.Transacao;
import com.efinanceiro.dominio.Usuario;
import com.efinanceiro.dto.requisicao.RequisicaoTransacao;
import com.efinanceiro.dto.resposta.RespostaResumoSaldo;
import com.efinanceiro.dto.resposta.RespostaTotalDia;
import com.efinanceiro.dto.resposta.RespostaTransacao;
import com.efinanceiro.excecao.DadosInvalidosException;
import com.efinanceiro.excecao.RecursoNaoEncontradoException;
import com.efinanceiro.repositorio.RepositorioTransacao;
import com.efinanceiro.repositorio.projecao.TotalPorDia;
import com.efinanceiro.repositorio.projecao.TotalPorTipo;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Service
@Transactional
public class ServicoTransacao {

    // Mais recente primeiro; o id desempata transações do mesmo dia, pra paginação não repetir nem pular itens
    // O gráfico de tendência pede no máximo 12 anos; a folga cobre o começo e o fim de ano parciais
    private static final int MAXIMO_ANOS_TOTAIS_POR_DIA = 13;

    private static final Sort ORDENACAO = Sort.by(Sort.Order.desc("dataTransacao"), Sort.Order.desc("id"));

    private final RepositorioTransacao repositorioTransacao;
    private final BuscadorRecursosDoUsuario buscadorRecursosDoUsuario;
    private final ServicoTag servicoTag;
    private final Clock relogio;

    public ServicoTransacao(RepositorioTransacao repositorioTransacao,
                             BuscadorRecursosDoUsuario buscadorRecursosDoUsuario,
                             ServicoTag servicoTag,
                             Clock relogio) {
        this.repositorioTransacao = repositorioTransacao;
        this.buscadorRecursosDoUsuario = buscadorRecursosDoUsuario;
        this.servicoTag = servicoTag;
        this.relogio = relogio;
    }

    /**
     * Lista as transações do usuário autenticado que passam no filtro (conta, cartão, período). Sem
     * página e tamanho, devolve todas as do filtro; com eles, só a página pedida.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param filtro Filtros opcionais de conta, cartão e período
     * @param pagina Número da página (começando em 0), ou null para não paginar
     * @param tamanho Quantidade de itens por página, ou null para não paginar
     * @return Página de transações ordenadas da mais recente pra mais antiga
     */
    @Transactional(readOnly = true)
    public Page<RespostaTransacao> listarTransacoes(String emailUsuario, FiltroTransacoes filtro, Integer pagina, Integer tamanho) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);

        if (filtro.inicio() != null && filtro.fim() != null && filtro.fim().isBefore(filtro.inicio())) {
            throw new DadosInvalidosException("A data final não pode ser antes da inicial");
        }

        return repositorioTransacao.findAll(montarEspecificacao(usuario.getId(), filtro), montarPaginacao(pagina, tamanho))
                .map(this::paraResposta);
    }

    /**
     * Soma entradas e saídas por dia num período, filtrado por conta se informado — base do gráfico
     * de tendência. Dias sem movimentação não aparecem.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param inicio Data inicial (inclusive)
     * @param fim Data final (inclusive)
     * @param contaId Id da conta para filtrar, ou null para todas as contas
     * @return Totais por dia, em ordem de data
     */
    @Transactional(readOnly = true)
    public List<RespostaTotalDia> somarPorDia(String emailUsuario, LocalDate inicio, LocalDate fim, Long contaId) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);

        if (fim.isBefore(inicio)) {
            throw new DadosInvalidosException("A data final não pode ser antes da inicial");
        }

        if (inicio.plusYears(MAXIMO_ANOS_TOTAIS_POR_DIA).isBefore(fim)) {
            throw new DadosInvalidosException("O período pode ter no máximo " + MAXIMO_ANOS_TOTAIS_POR_DIA + " anos");
        }

        List<TotalPorDia> totais = contaId == null
                ? repositorioTransacao.somarPorDia(usuario.getId(), inicio, fim)
                : repositorioTransacao.somarPorDiaNaConta(usuario.getId(), contaId, inicio, fim);

        Map<LocalDate, BigDecimal[]> porDia = new TreeMap<>();

        for (TotalPorDia total : totais) {
            BigDecimal[] dia = porDia.computeIfAbsent(total.data(), data -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
            int posicao = total.tipo() == TipoTransacao.ENTRADA ? 0 : 1;
            dia[posicao] = dia[posicao].add(total.total());
        }

        return porDia.entrySet().stream()
                .map(dia -> new RespostaTotalDia(dia.getKey(), dia.getValue()[0], dia.getValue()[1]))
                .toList();
    }

    /**
     * Calcula o resumo financeiro (saldo, entradas e saídas) do usuário autenticado, filtrado por conta se informado.
     * Considera só transações já ocorridas (data <= hoje): parcelas futuras de recorrências ainda não
     * "aconteceram" e não devem descontar o saldo disponível antes da hora. A soma é feita no banco.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param contaId Id da conta para filtrar, ou null para todas as contas
     * @return Resumo com saldo, total de entradas e total de saídas
     */
    @Transactional(readOnly = true)
    public RespostaResumoSaldo buscarResumo(String emailUsuario, Long contaId) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        LocalDate hoje = LocalDate.now(relogio);

        List<TotalPorTipo> totais = contaId == null
                ? repositorioTransacao.somarPorTipoAte(usuario.getId(), hoje)
                : repositorioTransacao.somarPorTipoNaContaAte(usuario.getId(), contaId, hoje);

        BigDecimal totalEntradas = totalDoTipo(totais, TipoTransacao.ENTRADA);
        BigDecimal totalSaidas = totalDoTipo(totais, TipoTransacao.SAIDA);
        BigDecimal saldo = totalEntradas.subtract(totalSaidas);

        // Transferência não é entrada nem saída: no total de todas as contas ela se anula; numa conta
        // só, muda o saldo (entra no destino, sai da origem) sem mexer nos totais
        if (contaId != null) {
            saldo = saldo
                    .add(repositorioTransacao.somarTransferenciasRecebidasAte(usuario.getId(), contaId, hoje))
                    .subtract(repositorioTransacao.somarTransferenciasEnviadasAte(usuario.getId(), contaId, hoje));
        }

        return new RespostaResumoSaldo(saldo, totalEntradas, totalSaidas);
    }

    /**
     * Cria uma nova transação para o usuário autenticado. Com cartão, a data informada é a da
     * compra e a transação cai no vencimento da fatura correspondente.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param requisicao Dados da transação
     * @return Transação criada
     */
    public RespostaTransacao criarTransacao(String emailUsuario, RequisicaoTransacao requisicao) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);

        Transacao transacao = new Transacao();
        transacao.setUsuario(usuario);
        preencherTransacao(transacao, requisicao, usuario);

        repositorioTransacao.save(transacao);
        return paraResposta(transacao);
    }

    /**
     * Atualiza uma transação existente do usuário autenticado. Se ela for parcela de uma
     * recorrência, continua vinculada e mantém o número da parcela, mesmo que a data mude. Com
     * cartão, a data informada é a da compra e a parcela cai no vencimento da fatura dela.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param id Id da transação a atualizar
     * @param requisicao Novos dados da transação
     * @return Transação atualizada
     */
    public RespostaTransacao atualizarTransacao(String emailUsuario, Long id, RequisicaoTransacao requisicao) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Transacao transacao = buscarTransacaoDoUsuario(usuario.getId(), id);

        preencherTransacao(transacao, requisicao, usuario);

        repositorioTransacao.save(transacao);
        return paraResposta(transacao);
    }

    /**
     * Exclui uma transação do usuário autenticado.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param id Id da transação a excluir
     */
    public void excluirTransacao(String emailUsuario, Long id) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Transacao transacao = buscarTransacaoDoUsuario(usuario.getId(), id);
        repositorioTransacao.delete(transacao);
    }

    private Specification<Transacao> montarEspecificacao(Long usuarioId, FiltroTransacoes filtro) {
        Specification<Transacao> especificacao = (raiz, consulta, cb) -> cb.equal(raiz.get("usuario").get("id"), usuarioId);

        // Na conta entram também as transferências que chegam nela
        if (filtro.contaId() != null) {
            especificacao = especificacao.and((raiz, consulta, cb) -> cb.or(
                    cb.equal(raiz.get("conta").get("id"), filtro.contaId()),
                    cb.equal(raiz.join("contaDestino", JoinType.LEFT).get("id"), filtro.contaId())));
        }

        if (filtro.tag() != null && !filtro.tag().isBlank()) {
            String tag = ServicoTag.normalizar(filtro.tag());
            especificacao = especificacao.and((raiz, consulta, cb) -> cb.equal(raiz.join("tags").get("nome"), tag));
        }

        if (filtro.cartaoId() != null) {
            especificacao = especificacao.and((raiz, consulta, cb) -> cb.equal(raiz.get("cartao").get("id"), filtro.cartaoId()));
        }

        if (filtro.inicio() != null) {
            especificacao = especificacao.and((raiz, consulta, cb) -> cb.greaterThanOrEqualTo(raiz.get("dataTransacao"), filtro.inicio()));
        }

        if (filtro.fim() != null) {
            especificacao = especificacao.and((raiz, consulta, cb) -> cb.lessThanOrEqualTo(raiz.get("dataTransacao"), filtro.fim()));
        }

        return especificacao;
    }

    private Pageable montarPaginacao(Integer pagina, Integer tamanho) {
        if (pagina == null && tamanho == null) {
            return Pageable.unpaged(ORDENACAO);
        }

        return PageRequest.of(pagina != null ? pagina : 0, tamanho != null ? tamanho : 50, ORDENACAO);
    }

    private void preencherTransacao(Transacao transacao, RequisicaoTransacao requisicao, Usuario usuario) {
        LocalDate data = requisicao.dataTransacao() != null ? requisicao.dataTransacao() : LocalDate.now(relogio);

        transacao.setDescricao(requisicao.descricao());
        transacao.setValor(requisicao.valor());
        transacao.setTipo(requisicao.tipo());
        transacao.setConta(buscadorRecursosDoUsuario.buscarConta(requisicao.contaId(), usuario.getId()));
        transacao.setTags(servicoTag.resolverTags(usuario, requisicao.tags()));

        if (requisicao.tipo() == TipoTransacao.TRANSFERENCIA) {
            preencherTransferencia(transacao, requisicao, usuario, data);
            return;
        }

        transacao.setContaDestino(null);
        transacao.setCategoria(resolverCategoria(requisicao.categoriaId(), requisicao.tipo(), usuario));
        transacao.setCartao(buscadorRecursosDoUsuario.buscarCartaoOpcional(requisicao.cartaoId(), usuario.getId()));
        CalculadoraFatura.aplicarData(transacao, data);
    }

    // Transferência: sai da conta informada e entra na de destino; sem categoria, cartão nem parcela
    private void preencherTransferencia(Transacao transacao, RequisicaoTransacao requisicao, Usuario usuario, LocalDate data) {
        if (transacao.getRecorrencia() != null || transacao.getAssinatura() != null) {
            throw new DadosInvalidosException("Parcela de recorrência ou cobrança de assinatura não pode virar transferência");
        }

        if (requisicao.contaDestinoId() == null) {
            throw new DadosInvalidosException("Escolha a conta que recebe a transferência");
        }

        if (requisicao.contaDestinoId().equals(requisicao.contaId())) {
            throw new DadosInvalidosException("A conta de destino precisa ser diferente da de origem");
        }

        if (requisicao.cartaoId() != null) {
            throw new DadosInvalidosException("Transferência não usa cartão");
        }

        transacao.setContaDestino(buscadorRecursosDoUsuario.buscarConta(requisicao.contaDestinoId(), usuario.getId()));
        transacao.setCategoria(null);
        transacao.setCartao(null);
        transacao.setDataCompra(null);
        transacao.setDataTransacao(data);
    }

    private Categoria resolverCategoria(Long categoriaId, TipoTransacao tipo, Usuario usuario) {
        if (categoriaId == null) {
            throw new DadosInvalidosException("A categoria é obrigatória");
        }

        Categoria categoria = buscadorRecursosDoUsuario.buscarCategoria(categoriaId, usuario.getId());

        if (categoria.getTipo() != tipo) {
            throw new DadosInvalidosException("A categoria não é do mesmo tipo da movimentação");
        }

        return categoria;
    }

    private BigDecimal totalDoTipo(List<TotalPorTipo> totais, TipoTransacao tipo) {
        return totais.stream()
                .filter(total -> total.tipo() == tipo)
                .map(TotalPorTipo::total)
                .findFirst()
                .orElse(BigDecimal.ZERO);
    }

    private Transacao buscarTransacaoDoUsuario(Long usuarioId, Long id) {
        return repositorioTransacao.findByIdAndUsuarioId(id, usuarioId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Transação não encontrada"));
    }

    private RespostaTransacao paraResposta(Transacao transacao) {
        Cartao cartao = transacao.getCartao();
        Conta conta = transacao.getConta();
        Recorrencia recorrencia = transacao.getRecorrencia();

        Categoria categoria = transacao.getCategoria();
        Conta contaDestino = transacao.getContaDestino();

        return new RespostaTransacao(
                transacao.getId(),
                transacao.getDescricao(),
                transacao.getValor(),
                transacao.getTipo(),
                conta.getId(),
                conta.getNome(),
                categoria != null ? categoria.getId() : null,
                categoria != null ? categoria.getNome() : null,
                cartao != null ? cartao.getId() : null,
                cartao != null ? cartao.getNome() : null,
                transacao.getDataTransacao(),
                transacao.getDataCompra(),
                recorrencia != null ? recorrencia.getId() : null,
                recorrencia != null ? transacao.getNumeroParcela() : null,
                recorrencia != null ? recorrencia.getTotalParcelas() : null,
                transacao.getAssinatura() != null ? transacao.getAssinatura().getId() : null,
                contaDestino != null ? contaDestino.getId() : null,
                contaDestino != null ? contaDestino.getNome() : null,
                ServicoTag.nomes(transacao.getTags())
        );
    }
}
