package com.efinanceiro.controlador;

import com.efinanceiro.dto.requisicao.RequisicaoOrcamento;
import com.efinanceiro.dto.resposta.RespostaOrcamento;
import com.efinanceiro.servico.ServicoOrcamento;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;

@RestController
@RequestMapping("/api/orcamentos")
public class ControladorOrcamento {

    private final ServicoOrcamento servicoOrcamento;

    public ControladorOrcamento(ServicoOrcamento servicoOrcamento) {
        this.servicoOrcamento = servicoOrcamento;
    }

    /**
     * Lista os orçamentos com o gasto do mês.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param mes Mês no formato AAAA-MM (opcional, padrão: mês atual)
     * @return Orçamentos com limite, gasto e percentual
     */
    @GetMapping
    public ResponseEntity<List<RespostaOrcamento>> listarOrcamentos(
            Authentication autenticacao,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth mes) {
        return ResponseEntity.ok(servicoOrcamento.listarOrcamentos(autenticacao.getName(), mes));
    }

    /**
     * Cria o orçamento de uma categoria de saída.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param requisicao Categoria e limite mensal
     * @return Orçamento criado
     */
    @PostMapping
    public ResponseEntity<RespostaOrcamento> criarOrcamento(Authentication autenticacao,
                                                            @Valid @RequestBody RequisicaoOrcamento requisicao) {
        return ResponseEntity.status(HttpStatus.CREATED).body(servicoOrcamento.criarOrcamento(autenticacao.getName(), requisicao));
    }

    /**
     * Muda o limite de um orçamento.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param id Id do orçamento
     * @param requisicao Novo limite (a categoria é ignorada)
     * @return Orçamento atualizado
     */
    @PutMapping("/{id}")
    public ResponseEntity<RespostaOrcamento> atualizarOrcamento(Authentication autenticacao,
                                                                @PathVariable Long id,
                                                                @Valid @RequestBody RequisicaoOrcamento requisicao) {
        return ResponseEntity.ok(servicoOrcamento.atualizarOrcamento(autenticacao.getName(), id, requisicao));
    }

    /**
     * Exclui um orçamento.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param id Id do orçamento
     * @return 204 sem corpo
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> excluirOrcamento(Authentication autenticacao, @PathVariable Long id) {
        servicoOrcamento.excluirOrcamento(autenticacao.getName(), id);
        return ResponseEntity.noContent().build();
    }
}
