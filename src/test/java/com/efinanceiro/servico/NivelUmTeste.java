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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Transferência, subcategorias, orçamento, tags, "esta e as próximas" e pagamento de fatura no
 * extrato. Relógio de teste em 15/03/2026.
 */
class NivelUmTeste extends TesteIntegracao {

    private Long criar(String token, String rota, String corpo) throws Exception {
        String resposta = mockMvc.perform(comToken(post(rota), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return ((Number) JsonPath.read(resposta, "$.id")).longValue();
    }

    private Long criarConta(String token, String nome) throws Exception {
        return criar(token, "/api/contas", """
                {"nome": "%s", "corFundo": "#E1F5EE", "corTexto": "#0F6E56"}
                """.formatted(nome));
    }

    private Long criarSubcategoria(String token, String nome, long categoriaPaiId) throws Exception {
        return criar(token, "/api/categorias", """
                {"nome": "%s", "tipo": "SAIDA", "icone": "car", "tom": "brand", "categoriaPaiId": %d}
                """.formatted(nome, categoriaPaiId));
    }

    private String transferencia(Long origem, Long destino, String valor, String data) {
        return """
                {"descricao": "Reserva", "valor": %s, "tipo": "TRANSFERENCIA", "contaId": %d, "contaDestinoId": %d,
                 "dataTransacao": "%s"}
                """.formatted(valor, origem, destino, data);
    }

    @Test
    void transferenciaMudaOSaldoDasContasMasNaoOTotalNemOsGraficos() throws Exception {
        String token = cadastrarUsuario();
        Long corrente = idContaPadrao(token);
        Long reserva = criarConta(token, "Reserva");

        criarTransacao(token, corrente, "ENTRADA", "1000.00", "2026-03-01", null);
        criar(token, "/api/transacoes", transferencia(corrente, reserva, "300.00", "2026-03-10"));

        mockMvc.perform(comToken(get("/api/transacoes/resumo"), token))
                .andExpect(jsonPath("$.saldo").value(1000.00))
                .andExpect(jsonPath("$.totalEntradas").value(1000.00))
                .andExpect(jsonPath("$.totalSaidas").value(0));
        mockMvc.perform(comToken(get("/api/transacoes/resumo").param("contaId", corrente.toString()), token))
                .andExpect(jsonPath("$.saldo").value(700.00))
                .andExpect(jsonPath("$.totalSaidas").value(0));
        mockMvc.perform(comToken(get("/api/transacoes/resumo").param("contaId", reserva.toString()), token))
                .andExpect(jsonPath("$.saldo").value(300.00));

        // A transferência aparece no extrato das duas contas
        mockMvc.perform(comToken(get("/api/transacoes").param("contaId", reserva.toString()), token))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].tipo").value("TRANSFERENCIA"))
                .andExpect(jsonPath("$[0].nomeContaDestino").value("Reserva"))
                .andExpect(jsonPath("$[0].categoriaId").doesNotExist());

        mockMvc.perform(comToken(get("/api/transacoes/totais-por-dia")
                        .param("inicio", "2026-03-01").param("fim", "2026-03-31"), token))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].saidas").value(0));
    }

    @Test
    void transferenciaPrecisaDeOutraContaENaoUsaCartao() throws Exception {
        String token = cadastrarUsuario();
        Long corrente = idContaPadrao(token);

        mockMvc.perform(comToken(post("/api/transacoes"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(transferencia(corrente, corrente, "10.00", "2026-03-10")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("A conta de destino precisa ser diferente da de origem"));

        mockMvc.perform(comToken(post("/api/transacoes"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"descricao": "x", "valor": 10, "tipo": "SAIDA", "contaId": %d, "dataTransacao": "2026-03-10"}
                                """.formatted(corrente)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("A categoria é obrigatória"));
    }

    @Test
    void excluirContaApagaAsTransferenciasQueChegamNela() throws Exception {
        String token = cadastrarUsuario();
        Long corrente = idContaPadrao(token);
        Long reserva = criarConta(token, "Reserva");

        criar(token, "/api/transacoes", transferencia(corrente, reserva, "300.00", "2026-03-10"));

        mockMvc.perform(comToken(delete("/api/contas/" + reserva), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"senha\": \"%s\"}".formatted(SENHA_PADRAO)))
                .andExpect(status().isNoContent());

        mockMvc.perform(comToken(get("/api/transacoes"), token))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void subcategoriaTemUmNivelSoEOrcamentoDaMaeSomaAsFilhas() throws Exception {
        String token = cadastrarUsuario();
        Long conta = idContaPadrao(token);
        Long mercado = criarSubcategoria(token, "Mercado", CATEGORIA_ALIMENTACAO);

        String categorias = mockMvc.perform(comToken(get("/api/categorias"), token)).andReturn().getResponse().getContentAsString();
        assertThat((List<Integer>) JsonPath.read(categorias, "$[?(@.nome == 'Mercado')].categoriaPaiId")).containsExactly((int) CATEGORIA_ALIMENTACAO);

        // Filha de filha não pode
        mockMvc.perform(comToken(post("/api/categorias"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nome": "Hortifruti", "tipo": "SAIDA", "icone": "car", "tom": "brand", "categoriaPaiId": %d}
                                """.formatted(mercado)))
                .andExpect(status().isBadRequest());

        // Mãe de outro tipo também não
        mockMvc.perform(comToken(post("/api/categorias"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nome": "Bico", "tipo": "SAIDA", "icone": "car", "tom": "brand", "categoriaPaiId": %d}
                                """.formatted(CATEGORIA_RENDA)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(comToken(post("/api/transacoes"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"descricao": "Feira", "valor": 120, "tipo": "SAIDA", "contaId": %d, "categoriaId": %d,
                                 "dataTransacao": "2026-03-05"}
                                """.formatted(conta, mercado)))
                .andExpect(status().isCreated());
        mockMvc.perform(comToken(post("/api/transacoes"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"descricao": "Lanche", "valor": 40, "tipo": "SAIDA", "contaId": %d, "categoriaId": %d,
                                 "dataTransacao": "2026-03-06"}
                                """.formatted(conta, CATEGORIA_ALIMENTACAO)))
                .andExpect(status().isCreated());

        Long orcamento = criar(token, "/api/orcamentos", """
                {"categoriaId": %d, "valorLimite": 200}
                """.formatted(CATEGORIA_ALIMENTACAO));

        mockMvc.perform(comToken(get("/api/orcamentos").param("mes", "2026-03"), token))
                .andExpect(jsonPath("$[0].nomeCategoria").value("Alimentação"))
                .andExpect(jsonPath("$[0].gasto").value(160.00))
                .andExpect(jsonPath("$[0].percentual").value(80));
        mockMvc.perform(comToken(get("/api/orcamentos").param("mes", "2026-04"), token))
                .andExpect(jsonPath("$[0].gasto").value(0));

        // Um orçamento por categoria; de entrada não vale
        mockMvc.perform(comToken(post("/api/orcamentos"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoriaId\": %d, \"valorLimite\": 50}".formatted(CATEGORIA_ALIMENTACAO)))
                .andExpect(status().isConflict());
        mockMvc.perform(comToken(post("/api/orcamentos"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoriaId\": %d, \"valorLimite\": 50}".formatted(CATEGORIA_RENDA)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(comToken(put("/api/orcamentos/" + orcamento), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoriaId\": %d, \"valorLimite\": 100}".formatted(CATEGORIA_ALIMENTACAO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valorLimite").value(100));
        mockMvc.perform(comToken(delete("/api/orcamentos/" + orcamento), token))
                .andExpect(status().isNoContent());
    }

    @Test
    void excluirCategoriaMaeLevaAsFilhasProPrimeiroNivelEApagaOOrcamento() throws Exception {
        String token = cadastrarUsuario();
        Long casa = criar(token, "/api/categorias", """
                {"nome": "Casa", "tipo": "SAIDA", "icone": "car", "tom": "brand"}
                """);
        criarSubcategoria(token, "Limpeza", casa);
        criar(token, "/api/orcamentos", "{\"categoriaId\": %d, \"valorLimite\": 300}".formatted(casa));

        mockMvc.perform(comToken(delete("/api/categorias/" + casa), token))
                .andExpect(status().isOk());

        String categorias = mockMvc.perform(comToken(get("/api/categorias"), token)).andReturn().getResponse().getContentAsString();
        assertThat((List<Object>) JsonPath.read(categorias, "$[?(@.nome == 'Limpeza')].categoriaPaiId")).containsExactly((Object) null);
        mockMvc.perform(comToken(get("/api/orcamentos"), token))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void tagsSaoNormalizadasEFiltramALista() throws Exception {
        String token = cadastrarUsuario();
        Long conta = idContaPadrao(token);

        String hotel = mockMvc.perform(comToken(post("/api/transacoes"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"descricao": "Hotel", "valor": 500, "tipo": "SAIDA", "contaId": %d, "categoriaId": 5,
                                 "dataTransacao": "2026-03-05", "tags": ["#Viagem", "praia", "viagem"]}
                                """.formatted(conta)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(hotel, "$.tags")).containsExactly("praia", "viagem");
        criarTransacao(token, conta, "SAIDA", "30.00", "2026-03-06", null);

        String tags = mockMvc.perform(comToken(get("/api/tags"), token)).andReturn().getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(tags, "$[*].nome")).containsExactly("praia", "viagem");
        mockMvc.perform(comToken(get("/api/transacoes").param("tag", "#VIAGEM"), token))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].descricao").value("Hotel"));

        // Outro usuário não enxerga as tags
        String outro = cadastrarUsuario();
        mockMvc.perform(comToken(get("/api/tags"), outro))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void parcelaEditaEExcluiNestaENasProximas() throws Exception {
        String token = cadastrarUsuario();
        Long conta = idContaPadrao(token);
        Long recorrencia = criar(token, "/api/recorrencias", """
                {"descricao": "Curso", "valor": 50, "tipo": "SAIDA", "categoriaId": 5, "contaId": %d,
                 "totalParcelas": 6, "dataInicio": "2026-01-15"}
                """.formatted(conta));

        // Da parcela 2 em diante (mesmo já tendo passado)
        mockMvc.perform(comToken(put("/api/recorrencias/" + recorrencia), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"descricao": "Curso", "valor": 80, "tipo": "SAIDA", "categoriaId": 5, "contaId": %d,
                                 "totalParcelas": 6, "dataInicio": "2026-01-15", "alcance": "A_PARTIR_DA_PARCELA", "parcelaInicial": 2}
                                """.formatted(conta)))
                .andExpect(status().isOk());

        String lista = mockMvc.perform(comToken(get("/api/transacoes"), token)).andReturn().getResponse().getContentAsString();
        assertThat((List<Number>) JsonPath.read(lista, "$[*].valor")).extracting(Number::doubleValue)
                .containsExactly(80.0, 80.0, 80.0, 80.0, 80.0, 50.0);

        // Exclui da 4 em diante: sobram 3 e a recorrência passa a ter 3 parcelas
        mockMvc.perform(comToken(delete("/api/recorrencias/" + recorrencia).param("aPartirDaParcela", "4"), token))
                .andExpect(status().isNoContent());

        lista = mockMvc.perform(comToken(get("/api/transacoes"), token)).andReturn().getResponse().getContentAsString();
        assertThat((List<Integer>) JsonPath.read(lista, "$[*].numeroParcela")).containsExactly(3, 2, 1);
        mockMvc.perform(comToken(get("/api/recorrencias"), token))
                .andExpect(jsonPath("$[0].totalParcelas").value(3));

        mockMvc.perform(comToken(delete("/api/recorrencias/" + recorrencia).param("aPartirDaParcela", "9"), token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void pagamentoDeFaturaApareceNoExtratoDaContaQuePagou() throws Exception {
        String token = cadastrarUsuario();
        Long pessoal = idContaPadrao(token);
        Long corrente = criarConta(token, "Corrente");
        Long cartao = criar(token, "/api/cartoes", """
                {"nome": "Nubank", "corFundo": "#111111", "corTexto": "#FFFFFF", "diaFechamento": 3, "diaVencimento": 10}
                """);

        criarTransacao(token, pessoal, "SAIDA", "100.00", "2026-02-20", cartao);
        mockMvc.perform(comToken(post("/api/cartoes/" + cartao + "/faturas/2026-03-10/pagamento"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contaId\": %d, \"dataPagamento\": \"2026-03-11\"}".formatted(corrente)))
                .andExpect(status().isOk());

        mockMvc.perform(comToken(get("/api/cartoes/pagamentos")
                        .param("inicio", "2026-03-01").param("fim", "2026-03-31").param("contaId", corrente.toString()), token))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].nomeCartao").value("Nubank"))
                .andExpect(jsonPath("$[0].valorPago").value(100.00))
                .andExpect(jsonPath("$[0].pagaEm").value("2026-03-11"));
        mockMvc.perform(comToken(get("/api/cartoes/pagamentos")
                        .param("inicio", "2026-03-01").param("fim", "2026-03-31").param("contaId", pessoal.toString()), token))
                .andExpect(jsonPath("$.length()").value(0));
    }
}
