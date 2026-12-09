package com.efinanceiro.dto.resposta;

import com.efinanceiro.dominio.TipoTransacao;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record RespostaTransacao(
        Long id,
        String descricao,
        BigDecimal valor,
        TipoTransacao tipo,
        Long contaId,
        String nomeConta,
        Long categoriaId,
        String nomeCategoria,
        Long cartaoId,
        String nomeCartao,
        LocalDate dataTransacao,
        LocalDate dataCompra,
        Long recorrenciaId,
        Integer numeroParcela,
        Integer totalParcelas,
        Long assinaturaId,
        Long contaDestinoId,
        String nomeContaDestino,
        List<String> tags
) {
}
