package com.efinanceiro.servico;

import java.time.LocalDate;

/**
 * Filtros opcionais da lista de transações. Campo nulo = sem filtro.
 *
 * @param contaId Conta das transações (de origem ou, na transferência, de destino)
 * @param cartaoId Cartão das transações
 * @param inicio Data inicial (inclusive), pela data da transação
 * @param fim Data final (inclusive), pela data da transação
 * @param tag Nome de uma tag (com ou sem "#")
 */
public record FiltroTransacoes(Long contaId, Long cartaoId, LocalDate inicio, LocalDate fim, String tag) {

    /**
     * Filtro vazio: todas as transações do usuário.
     *
     * @return Filtro sem restrição
     */
    public static FiltroTransacoes todas() {
        return new FiltroTransacoes(null, null, null, null, null);
    }
}
