package com.efinanceiro.servico;

import com.efinanceiro.suporte.TesteIntegracao;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pagamento de fatura. Relógio de teste em 15/03/2026; cartão que fecha dia 3 e vence dia 10:
 * compra até 02/03 vence em 10/03 (já vencida), compra a partir de 03/03 vence em 10/04 (atual).
 */
class FaturaPagaTeste extends TesteIntegracao {

    private Long criarCartao(String token, int diaFechamento, int diaVencimento) throws Exception {
        String resposta = mockMvc.perform(comToken(post("/api/cartoes"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nome": "Nubank", "corFundo": "#111111", "corTexto": "#FFFFFF", "diaFechamento": %d, "diaVencimento": %d}
                                """.formatted(diaFechamento, diaVencimento)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return ((Number) JsonPath.read(resposta, "$.id")).longValue();
    }

    private Long criarConta(String token, String nome) throws Exception {
        String resposta = mockMvc.perform(comToken(post("/api/contas"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nome": "%s", "corFundo": "#E1F5EE", "corTexto": "#0F6E56"}
                                """.formatted(nome)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return ((Number) JsonPath.read(resposta, "$.id")).longValue();
    }

    private void pagar(String token, Long cartaoId, String vencimento, Long contaId, int statusEsperado) throws Exception {
        mockMvc.perform(comToken(post("/api/cartoes/" + cartaoId + "/faturas/" + vencimento + "/pagamento"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contaId\": %d}".formatted(contaId)))
                .andExpect(status().is(statusEsperado));
    }

    @Test
    void compraNoCartaoSoDescontaDoSaldoDaContaQuePagouAFatura() throws Exception {
        String token = cadastrarUsuario();
        Long pessoal = idContaPadrao(token);
        Long corrente = criarConta(token, "Corrente");
        Long cartaoId = criarCartao(token, 3, 10);

        criarTransacao(token, corrente, "ENTRADA", "1000.00", "2026-03-01", null);
        criarTransacao(token, pessoal, "SAIDA", "100.00", "2026-02-20", cartaoId);

        // Venceu em 10/03 e não foi paga: não desconta de ninguém
        mockMvc.perform(comToken(get("/api/transacoes/resumo"), token))
                .andExpect(jsonPath("$.saldo").value(1000.00))
                .andExpect(jsonPath("$.totalSaidas").value(0));

        pagar(token, cartaoId, "2026-03-10", corrente, 200);

        mockMvc.perform(comToken(get("/api/transacoes/resumo"), token))
                .andExpect(jsonPath("$.saldo").value(900.00));
        mockMvc.perform(comToken(get("/api/transacoes/resumo").param("contaId", corrente.toString()), token))
                .andExpect(jsonPath("$.saldo").value(900.00))
                .andExpect(jsonPath("$.totalSaidas").value(100.00));
        mockMvc.perform(comToken(get("/api/transacoes/resumo").param("contaId", pessoal.toString()), token))
                .andExpect(jsonPath("$.totalSaidas").value(0));

        mockMvc.perform(comToken(delete("/api/cartoes/" + cartaoId + "/faturas/2026-03-10/pagamento"), token))
                .andExpect(status().isNoContent());

        mockMvc.perform(comToken(get("/api/transacoes/resumo"), token))
                .andExpect(jsonPath("$.saldo").value(1000.00));
    }

    @Test
    void listaAsFaturasComSituacaoEOCartaoMostraOValorEmAtraso() throws Exception {
        String token = cadastrarUsuario();
        Long contaId = idContaPadrao(token);
        Long cartaoId = criarCartao(token, 3, 10);

        criarTransacao(token, contaId, "SAIDA", "100.00", "2026-02-20", cartaoId);  // vence 10/03: atrasada
        criarTransacao(token, contaId, "ENTRADA", "15.00", "2026-03-01", cartaoId); // estorno na mesma fatura
        criarTransacao(token, contaId, "SAIDA", "30.00", "2026-03-14", cartaoId);   // vence 10/04: atual
        criarTransacao(token, contaId, "SAIDA", "40.00", "2026-04-05", cartaoId);   // vence 10/05: futura

        String faturas = mockMvc.perform(comToken(get("/api/cartoes/" + cartaoId + "/faturas"), token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat((List<String>) JsonPath.read(faturas, "$[*].vencimento")).containsExactly("2026-03-10", "2026-04-10", "2026-05-10");
        assertThat((List<String>) JsonPath.read(faturas, "$[*].situacao")).containsExactly("ATRASADA", "ABERTA", "FUTURA");
        assertThat(((Number) JsonPath.read(faturas, "$[0].total")).doubleValue()).isEqualTo(85.0);

        mockMvc.perform(comToken(get("/api/cartoes"), token))
                .andExpect(jsonPath("$[0].valorEmAtraso").value(85.00));

        pagar(token, cartaoId, "2026-03-10", contaId, 200);

        mockMvc.perform(comToken(get("/api/cartoes/" + cartaoId + "/faturas"), token))
                .andExpect(jsonPath("$[0].situacao").value("PAGA"))
                .andExpect(jsonPath("$[0].valorPago").value(85.00))
                .andExpect(jsonPath("$[0].pagaEm").value("2026-03-15"))
                .andExpect(jsonPath("$[0].contaPagamentoId").value(contaId));

        mockMvc.perform(comToken(get("/api/cartoes"), token))
                .andExpect(jsonPath("$[0].valorEmAtraso").value(0));
    }

    @Test
    void faturaFechadaQueAindaNaoVenceuPodeSerPagaMasAAbertaNao() throws Exception {
        String token = cadastrarUsuario();
        Long contaId = idContaPadrao(token);
        Long cartaoId = criarCartao(token, 12, 20);

        criarTransacao(token, contaId, "SAIDA", "50.00", "2026-03-05", cartaoId); // fechou 12/03, vence 20/03
        criarTransacao(token, contaId, "SAIDA", "60.00", "2026-03-14", cartaoId); // atual, vence 20/04

        mockMvc.perform(comToken(get("/api/cartoes/" + cartaoId + "/faturas"), token))
                .andExpect(jsonPath("$[0].situacao").value("FECHADA"))
                .andExpect(jsonPath("$[1].situacao").value("ABERTA"));

        pagar(token, cartaoId, "2026-04-20", contaId, 422);
        pagar(token, cartaoId, "2026-03-20", contaId, 200);
        pagar(token, cartaoId, "2026-03-20", contaId, 422);
    }

    @Test
    void naoPagaFaturaSemValorNemDeCartaoDeOutroUsuario() throws Exception {
        String token = cadastrarUsuario();
        Long contaId = idContaPadrao(token);
        Long cartaoId = criarCartao(token, 3, 10);

        pagar(token, cartaoId, "2026-03-10", contaId, 422);

        String outro = cadastrarUsuario();
        pagar(outro, cartaoId, "2026-03-10", idContaPadrao(outro), 404);
    }

    @Test
    void naoExcluiCartaoComParcelasPorVirOuAssinaturaAtiva() throws Exception {
        String token = cadastrarUsuario();
        Long contaId = idContaPadrao(token);
        Long comParcela = criarCartao(token, 3, 10);
        Long comAssinatura = criarCartao(token, 3, 10);
        Long soCompraAvulsa = criarCartao(token, 3, 10);

        mockMvc.perform(comToken(post("/api/recorrencias"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"descricao": "TV", "valor": 100, "tipo": "SAIDA", "categoriaId": 5, "contaId": %d,
                                 "cartaoId": %d, "totalParcelas": 3, "dataInicio": "2026-03-14"}
                                """.formatted(contaId, comParcela)))
                .andExpect(status().isCreated());

        mockMvc.perform(comToken(post("/api/assinaturas"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"descricao": "Streaming", "valor": 40, "periodicidade": "MENSAL", "categoriaId": 5,
                                 "contaId": %d, "cartaoId": %d, "dataInicio": "2026-03-01"}
                                """.formatted(contaId, comAssinatura)))
                .andExpect(status().isCreated());

        criarTransacao(token, contaId, "SAIDA", "20.00", "2026-03-14", soCompraAvulsa);

        mockMvc.perform(comToken(delete("/api/cartoes/" + comParcela), token))
                .andExpect(status().isUnprocessableContent());
        mockMvc.perform(comToken(delete("/api/cartoes/" + comAssinatura), token))
                .andExpect(status().isUnprocessableContent());
        mockMvc.perform(comToken(delete("/api/cartoes/" + soCompraAvulsa), token))
                .andExpect(status().isNoContent());
    }
}
