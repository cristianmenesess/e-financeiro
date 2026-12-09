package com.efinanceiro.repositorio;

import com.efinanceiro.dominio.FaturaPaga;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RepositorioFaturaPaga extends JpaRepository<FaturaPaga, Long> {

    /**
     * Lista os pagamentos de faturas de um cartão, com a conta do pagamento.
     *
     * @param cartaoId Id do cartão
     * @return Faturas pagas do cartão
     */
    @EntityGraph(attributePaths = {"conta"})
    List<FaturaPaga> findByCartaoId(Long cartaoId);

    /**
     * Busca o pagamento de uma fatura (cartão + vencimento).
     *
     * @param cartaoId Id do cartão
     * @param vencimento Vencimento da fatura
     * @return Pagamento da fatura, se ela estiver paga
     */
    Optional<FaturaPaga> findByCartaoIdAndVencimento(Long cartaoId, LocalDate vencimento);

    /**
     * Apaga todos os pagamentos de fatura de um usuário, num único DELETE — usado na exclusão do cadastro.
     *
     * @param usuarioId Id do usuário
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from FaturaPaga f where f.usuario.id = :usuarioId")
    void deleteByUsuarioId(@Param("usuarioId") Long usuarioId);

    /**
     * Lista os pagamentos de fatura de um usuário feitos num período, só os que guardam a conta (os
     * criados pela migração, de antes de existir o pagamento, não aparecem no extrato).
     *
     * @param usuarioId Id do usuário
     * @param inicio Data inicial (inclusive)
     * @param fim Data final (inclusive)
     * @return Pagamentos com cartão e conta
     */
    @EntityGraph(attributePaths = {"cartao", "conta"})
    List<FaturaPaga> findByUsuarioIdAndContaIsNotNullAndPagoEmBetweenOrderByPagoEmDesc(Long usuarioId, LocalDate inicio, LocalDate fim);

    /**
     * Mesma finalidade da variante acima, só os pagos com uma conta.
     *
     * @param usuarioId Id do usuário
     * @param contaId Conta do pagamento
     * @param inicio Data inicial (inclusive)
     * @param fim Data final (inclusive)
     * @return Pagamentos com cartão e conta
     */
    @EntityGraph(attributePaths = {"cartao", "conta"})
    List<FaturaPaga> findByUsuarioIdAndContaIdAndPagoEmBetweenOrderByPagoEmDesc(Long usuarioId, Long contaId, LocalDate inicio, LocalDate fim);
}
