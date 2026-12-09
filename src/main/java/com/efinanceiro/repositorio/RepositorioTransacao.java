package com.efinanceiro.repositorio;

import com.efinanceiro.dominio.Categoria;
import com.efinanceiro.dominio.TipoTransacao;
import com.efinanceiro.dominio.Transacao;
import com.efinanceiro.repositorio.projecao.GastoPorCartao;
import com.efinanceiro.repositorio.projecao.GastoPorCategoria;
import com.efinanceiro.repositorio.projecao.ParcelasPorRecorrencia;
import com.efinanceiro.repositorio.projecao.TotalPorDia;
import com.efinanceiro.repositorio.projecao.TotalPorTipo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RepositorioTransacao extends JpaRepository<Transacao, Long>, JpaSpecificationExecutor<Transacao> {

    /**
     * Lista as transações que atendem ao filtro (usuário, conta, cartão, período), já trazendo
     * conta, cartão, recorrência e categoria na mesma consulta.
     *
     * @param filtro Filtro montado com Specification
     * @param paginacao Página, tamanho e ordenação (ou sem paginação, só a ordenação)
     * @return Página de transações
     */
    @Override
    @EntityGraph(attributePaths = {"conta", "contaDestino", "cartao", "recorrencia", "categoria"})
    Page<Transacao> findAll(Specification<Transacao> filtro, Pageable paginacao);

    /**
     * Lista as transações de um usuário, já trazendo conta, cartão e recorrência na mesma consulta
     * (sem isso, montar a resposta dispara uma consulta extra por transação). A ordenação e a
     * paginação vêm do Pageable — Pageable.unpaged(ordenacao) devolve a lista inteira.
     *
     * @param usuarioId Id do usuário dono das transações
     * @param paginacao Página, tamanho e ordenação
     * @return Página de transações
     */
    @EntityGraph(attributePaths = {"conta", "cartao", "recorrencia", "categoria"})
    Page<Transacao> findByUsuarioId(Long usuarioId, Pageable paginacao);

    /**
     * Lista as transações de um usuário num intervalo de datas, usando a data da compra quando há
     * cartão — usado pra detectar possíveis duplicados numa importação.
     *
     * @param usuarioId Id do usuário
     * @param inicio Data inicial (inclusive)
     * @param fim Data final (inclusive)
     * @return Transações do período
     */
    @Query("""
            select t from Transacao t
            where t.usuario.id = :usuarioId and coalesce(t.dataCompra, t.dataTransacao) between :inicio and :fim
            """)
    List<Transacao> buscarPorDataInformada(@Param("usuarioId") Long usuarioId,
                                           @Param("inicio") LocalDate inicio,
                                           @Param("fim") LocalDate fim);

    /**
     * Lista as transações de um cartão depois de uma data — usado pra recalcular as faturas
     * futuras quando o fechamento ou o vencimento do cartão muda.
     *
     * @param cartaoId Id do cartão
     * @param data Data limite (exclusive)
     * @return Transações do cartão depois da data
     */
    List<Transacao> findByCartaoIdAndDataTransacaoGreaterThan(Long cartaoId, LocalDate data);

    /**
     * Verifica se o cartão ainda tem parcelas de recorrência por vir — usado pra impedir a exclusão
     * de um cartão com compra parcelada em andamento.
     *
     * @param cartaoId Id do cartão
     * @param data Data de referência (normalmente hoje)
     * @return true se houver parcela de recorrência no cartão depois da data
     */
    boolean existsByCartaoIdAndRecorrenciaIsNotNullAndDataTransacaoGreaterThan(Long cartaoId, LocalDate data);

    /**
     * Soma entradas e saídas que já descontam do saldo de um usuário, direto no banco: sem cartão,
     * as que já ocorreram (até a data informada — parcelas futuras de recorrências ainda não contam);
     * no cartão, as da fatura já paga, em qualquer data.
     *
     * @param usuarioId Id do usuário dono das transações
     * @param data Data de referência (normalmente hoje) — inclui transações sem cartão com data <= essa
     * @return Um total por tipo que tiver transações (tipo sem transação não aparece)
     */
    @Query("""
            select new com.efinanceiro.repositorio.projecao.TotalPorTipo(t.tipo, sum(t.valor))
            from Transacao t
            where t.usuario.id = :usuarioId
              and ((t.cartao is null and t.dataTransacao <= :data)
                or exists (select f.id from FaturaPaga f where f.cartao = t.cartao and f.vencimento = t.dataTransacao))
            group by t.tipo
            """)
    List<TotalPorTipo> somarPorTipoAte(@Param("usuarioId") Long usuarioId, @Param("data") LocalDate data);

    /**
     * Soma entradas e saídas que já descontam do saldo de uma conta — mesma regra da variante acima.
     * Compra no cartão desconta da conta de onde a fatura foi paga (ou da própria conta da compra,
     * nas faturas pagas antes de existir o pagamento, que não guardam a conta).
     *
     * @param usuarioId Id do usuário dono das transações
     * @param contaId Id da conta para filtrar
     * @param data Data de referência (normalmente hoje) — inclui transações sem cartão com data <= essa
     * @return Um total por tipo que tiver transações na conta
     */
    @Query("""
            select new com.efinanceiro.repositorio.projecao.TotalPorTipo(t.tipo, sum(t.valor))
            from Transacao t
            where t.usuario.id = :usuarioId
              and ((t.cartao is null and t.conta.id = :contaId and t.dataTransacao <= :data)
                or exists (select f.id from FaturaPaga f left join f.conta c
                           where f.cartao = t.cartao and f.vencimento = t.dataTransacao
                             and coalesce(c.id, t.conta.id) = :contaId))
            group by t.tipo
            """)
    List<TotalPorTipo> somarPorTipoNaContaAte(@Param("usuarioId") Long usuarioId,
                                              @Param("contaId") Long contaId,
                                              @Param("data") LocalDate data);

    /**
     * Busca uma transação pelo id, garantindo que pertence ao usuário informado.
     *
     * @param id Id da transação
     * @param usuarioId Id do usuário dono da transação
     * @return Transação encontrada, se existir e pertencer ao usuário
     */
    Optional<Transacao> findByIdAndUsuarioId(Long id, Long usuarioId);

    /**
     * Soma, numa consulta só, o gasto de cada cartão de um usuário por dia num intervalo de datas —
     * cada cartão tem o próprio ciclo de fatura, então a separação por fatura é feita depois.
     *
     * @param usuarioId Id do usuário dono dos cartões
     * @param tipo Tipo da transação (sempre SAIDA nesse uso)
     * @param inicio Data inicial do intervalo (inclusive)
     * @param fim Data final do intervalo (inclusive)
     * @return Um total por cartão e dia que tiver gastos no período
     */
    @Query("""
            select new com.efinanceiro.repositorio.projecao.GastoPorCartao(t.cartao.id, t.dataTransacao, sum(t.valor))
            from Transacao t
            where t.usuario.id = :usuarioId and t.cartao is not null and t.tipo = :tipo
              and t.dataTransacao between :inicio and :fim
            group by t.cartao.id, t.dataTransacao
            """)
    List<GastoPorCartao> somarPorCartaoEDia(@Param("usuarioId") Long usuarioId,
                                            @Param("tipo") TipoTransacao tipo,
                                            @Param("inicio") LocalDate inicio,
                                            @Param("fim") LocalDate fim);

    /**
     * Soma, por cartão e vencimento, as faturas de um usuário que venceram antes da data e não foram
     * pagas (saídas menos estornos) — usado pra mostrar o valor em atraso de cada cartão.
     *
     * @param usuarioId Id do usuário dono dos cartões
     * @param data Data de referência (normalmente hoje) — considera vencimentos antes dela
     * @return Um total por cartão e vencimento não pago
     */
    @Query("""
            select new com.efinanceiro.repositorio.projecao.GastoPorCartao(t.cartao.id, t.dataTransacao,
                sum(case when t.tipo = com.efinanceiro.dominio.TipoTransacao.SAIDA then t.valor else -t.valor end))
            from Transacao t
            where t.usuario.id = :usuarioId and t.cartao is not null and t.dataTransacao < :data
              and not exists (select f.id from FaturaPaga f where f.cartao = t.cartao and f.vencimento = t.dataTransacao)
            group by t.cartao.id, t.dataTransacao
            """)
    List<GastoPorCartao> somarFaturasNaoPagasAntesDe(@Param("usuarioId") Long usuarioId, @Param("data") LocalDate data);

    /**
     * Soma as transações de um cartão por vencimento e tipo — cada vencimento é uma fatura.
     *
     * @param cartaoId Id do cartão
     * @return Um total por vencimento e tipo
     */
    @Query("""
            select new com.efinanceiro.repositorio.projecao.TotalPorDia(t.dataTransacao, t.tipo, sum(t.valor))
            from Transacao t
            where t.cartao.id = :cartaoId
            group by t.dataTransacao, t.tipo
            """)
    List<TotalPorDia> somarPorVencimentoDoCartao(@Param("cartaoId") Long cartaoId);

    /**
     * Soma entradas e saídas de um usuário por dia num intervalo — usado no gráfico de tendência,
     * que agrupa por dia, mês ou ano sem precisar de todas as transações no front.
     *
     * @param usuarioId Id do usuário dono das transações
     * @param inicio Data inicial (inclusive)
     * @param fim Data final (inclusive)
     * @return Um total por dia e tipo que tiver transações no intervalo
     */
    @Query("""
            select new com.efinanceiro.repositorio.projecao.TotalPorDia(t.dataTransacao, t.tipo, sum(t.valor))
            from Transacao t
            where t.usuario.id = :usuarioId and t.dataTransacao between :inicio and :fim
              and t.tipo <> com.efinanceiro.dominio.TipoTransacao.TRANSFERENCIA
            group by t.dataTransacao, t.tipo
            """)
    List<TotalPorDia> somarPorDia(@Param("usuarioId") Long usuarioId,
                                  @Param("inicio") LocalDate inicio,
                                  @Param("fim") LocalDate fim);

    /**
     * Soma entradas e saídas de um usuário por dia numa conta — mesma finalidade da variante acima,
     * para quando o dashboard está filtrado por conta.
     *
     * @param usuarioId Id do usuário dono das transações
     * @param contaId Id da conta para filtrar
     * @param inicio Data inicial (inclusive)
     * @param fim Data final (inclusive)
     * @return Um total por dia e tipo que tiver transações na conta no intervalo
     */
    @Query("""
            select new com.efinanceiro.repositorio.projecao.TotalPorDia(t.dataTransacao, t.tipo, sum(t.valor))
            from Transacao t
            where t.usuario.id = :usuarioId and t.conta.id = :contaId and t.dataTransacao between :inicio and :fim
              and t.tipo <> com.efinanceiro.dominio.TipoTransacao.TRANSFERENCIA
            group by t.dataTransacao, t.tipo
            """)
    List<TotalPorDia> somarPorDiaNaConta(@Param("usuarioId") Long usuarioId,
                                         @Param("contaId") Long contaId,
                                         @Param("inicio") LocalDate inicio,
                                         @Param("fim") LocalDate fim);

    /**
     * Apaga todas as transações vinculadas a uma conta (inclusive transferências que chegam nela), num único DELETE — usado ao excluir a conta
     * em cascata (o delete derivado do Spring Data carregaria e apagaria uma transação por vez).
     *
     * @param contaId Id da conta cujas transações serão apagadas
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Transacao t where t.conta.id = :contaId or t.contaDestino.id = :contaId")
    void deleteByContaId(@Param("contaId") Long contaId);

    /**
     * Soma as saídas de um usuário por categoria num período (pela data da transação; no cartão, o
     * vencimento da fatura) — usado nos orçamentos, que somam também as subcategorias.
     *
     * @param usuarioId Id do usuário
     * @param inicio Data inicial (inclusive)
     * @param fim Data final (inclusive)
     * @return Um total por categoria que teve saída no período
     */
    @Query("""
            select new com.efinanceiro.repositorio.projecao.GastoPorCategoria(c.id, p.id, sum(t.valor))
            from Transacao t join t.categoria c left join c.categoriaPai p
            where t.usuario.id = :usuarioId and t.tipo = com.efinanceiro.dominio.TipoTransacao.SAIDA
              and t.dataTransacao between :inicio and :fim
            group by c.id, p.id
            """)
    List<GastoPorCategoria> somarSaidasPorCategoria(@Param("usuarioId") Long usuarioId,
                                                    @Param("inicio") LocalDate inicio,
                                                    @Param("fim") LocalDate fim);

    /**
     * Soma as transferências que chegaram numa conta até a data — entram no saldo dela.
     *
     * @param usuarioId Id do usuário
     * @param contaId Conta de destino
     * @param data Data de referência (normalmente hoje), inclusive
     * @return Total recebido (zero se não houver)
     */
    @Query("""
            select coalesce(sum(t.valor), 0) from Transacao t
            where t.usuario.id = :usuarioId and t.tipo = com.efinanceiro.dominio.TipoTransacao.TRANSFERENCIA
              and t.contaDestino.id = :contaId and t.dataTransacao <= :data
            """)
    BigDecimal somarTransferenciasRecebidasAte(@Param("usuarioId") Long usuarioId,
                                               @Param("contaId") Long contaId,
                                               @Param("data") LocalDate data);

    /**
     * Soma as transferências que saíram de uma conta até a data — saem do saldo dela.
     *
     * @param usuarioId Id do usuário
     * @param contaId Conta de origem
     * @param data Data de referência (normalmente hoje), inclusive
     * @return Total enviado (zero se não houver)
     */
    @Query("""
            select coalesce(sum(t.valor), 0) from Transacao t
            where t.usuario.id = :usuarioId and t.tipo = com.efinanceiro.dominio.TipoTransacao.TRANSFERENCIA
              and t.conta.id = :contaId and t.dataTransacao <= :data
            """)
    BigDecimal somarTransferenciasEnviadasAte(@Param("usuarioId") Long usuarioId,
                                              @Param("contaId") Long contaId,
                                              @Param("data") LocalDate data);

    /**
     * Conta quantas transações de uma recorrência ainda estão no futuro (depois da data
     * informada) — usado pra calcular "parcelas restantes".
     *
     * @param recorrenciaId Id da recorrência
     * @param data Data de referência (normalmente hoje) — conta transações com data > essa
     * @return Quantidade de transações futuras da recorrência
     */
    long countByRecorrenciaIdAndDataTransacaoGreaterThan(Long recorrenciaId, LocalDate data);

    /**
     * Conta, numa consulta só, as parcelas futuras de cada recorrência de um usuário — usado pra
     * listar as recorrências sem uma consulta por recorrência.
     *
     * @param usuarioId Id do usuário dono das recorrências
     * @param data Data de referência (normalmente hoje) — conta transações com data > essa
     * @return Uma contagem por recorrência que ainda tiver parcelas futuras
     */
    @Query("""
            select new com.efinanceiro.repositorio.projecao.ParcelasPorRecorrencia(t.recorrencia.id, count(t))
            from Transacao t
            where t.usuario.id = :usuarioId and t.recorrencia is not null and t.dataTransacao > :data
            group by t.recorrencia.id
            """)
    List<ParcelasPorRecorrencia> contarParcelasFuturasPorRecorrencia(@Param("usuarioId") Long usuarioId,
                                                                     @Param("data") LocalDate data);

    /**
     * Lista as parcelas de uma recorrência — usado ao editar a recorrência.
     *
     * @param recorrenciaId Id da recorrência
     * @return Parcelas da recorrência
     */
    List<Transacao> findByRecorrenciaId(Long recorrenciaId);

    /**
     * Apaga todas as cobranças de uma assinatura, num único DELETE — usado ao excluir a assinatura
     * ou ao refazer todas as cobranças.
     *
     * @param assinaturaId Id da assinatura
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Transacao t where t.assinatura.id = :assinaturaId")
    void deleteByAssinaturaId(@Param("assinaturaId") Long assinaturaId);

    /**
     * Apaga as cobranças de uma assinatura feitas depois de uma data (no cartão, conta a data da
     * compra, não o vencimento da fatura) — usado ao cancelar ou editar só as próximas cobranças.
     *
     * @param assinaturaId Id da assinatura
     * @param data Data de referência (normalmente hoje) — apaga cobranças com data > essa
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Transacao t where t.assinatura.id = :assinaturaId and coalesce(t.dataCompra, t.dataTransacao) > :data")
    void apagarCobrancasDepoisDe(@Param("assinaturaId") Long assinaturaId, @Param("data") LocalDate data);

    /**
     * Apaga todas as transações (passadas e futuras) de uma recorrência, num único DELETE — usado ao
     * excluir a recorrência.
     *
     * @param recorrenciaId Id da recorrência
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Transacao t where t.recorrencia.id = :recorrenciaId")
    void deleteByRecorrenciaId(@Param("recorrenciaId") Long recorrenciaId);

    /**
     * Apaga as parcelas de uma recorrência da informada em diante — "excluir esta e as próximas".
     *
     * @param recorrenciaId Id da recorrência
     * @param numeroParcela Primeira parcela apagada
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Transacao t where t.recorrencia.id = :recorrenciaId and t.numeroParcela >= :numeroParcela")
    void apagarParcelasAPartirDe(@Param("recorrenciaId") Long recorrenciaId, @Param("numeroParcela") int numeroParcela);

    /**
     * Apaga todas as transações de um usuário, num único DELETE — usado na exclusão do cadastro.
     *
     * @param usuarioId Id do usuário
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Transacao t where t.usuario.id = :usuarioId")
    void deleteByUsuarioId(@Param("usuarioId") Long usuarioId);

    /**
     * Move todas as transações de uma categoria pra outra, num único UPDATE — usado ao excluir uma
     * categoria personalizada.
     *
     * @param origem Categoria que vai ser excluída
     * @param destino Categoria fixa que recebe as transações
     * @return Quantidade de transações movidas
     */
    @Modifying(flushAutomatically = true)
    @Query("update Transacao t set t.categoria = :destino where t.categoria = :origem")
    int moverCategoria(@Param("origem") Categoria origem, @Param("destino") Categoria destino);
}
