package com.efinanceiro.controlador;

import com.efinanceiro.dto.requisicao.RequisicaoCartao;
import com.efinanceiro.dto.requisicao.RequisicaoPagamentoFatura;
import com.efinanceiro.dto.resposta.RespostaCartao;
import com.efinanceiro.dto.resposta.RespostaFatura;
import com.efinanceiro.dto.resposta.RespostaPagamentoFatura;
import com.efinanceiro.servico.ServicoCartao;
import com.efinanceiro.servico.ServicoFatura;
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

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/cartoes")
public class ControladorCartao {

    private final ServicoCartao servicoCartao;
    private final ServicoFatura servicoFatura;

    public ControladorCartao(ServicoCartao servicoCartao, ServicoFatura servicoFatura) {
        this.servicoCartao = servicoCartao;
        this.servicoFatura = servicoFatura;
    }

    /**
     * Lista os cartões do usuário autenticado.
     *
     * @param autenticacao Autenticação do usuário atual, injetada pelo Spring Security
     * @return Lista de cartões com o gasto do mês
     */
    @GetMapping
    public ResponseEntity<List<RespostaCartao>> listarCartoes(Authentication autenticacao) {
        return ResponseEntity.ok(servicoCartao.listarCartoes(autenticacao.getName()));
    }

    /**
     * Cria um novo cartão para o usuário autenticado.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param requisicao Dados do cartão
     * @return Cartão criado
     */
    @PostMapping
    public ResponseEntity<RespostaCartao> criarCartao(Authentication autenticacao,
                                                        @Valid @RequestBody RequisicaoCartao requisicao) {
        RespostaCartao resposta = servicoCartao.criarCartao(autenticacao.getName(), requisicao);
        return ResponseEntity.status(HttpStatus.CREATED).body(resposta);
    }

    /**
     * Atualiza um cartão existente do usuário autenticado.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param id Id do cartão
     * @param requisicao Novos dados do cartão
     * @return Cartão atualizado
     */
    @PutMapping("/{id}")
    public ResponseEntity<RespostaCartao> atualizarCartao(Authentication autenticacao,
                                                            @PathVariable Long id,
                                                            @Valid @RequestBody RequisicaoCartao requisicao) {
        return ResponseEntity.ok(servicoCartao.atualizarCartao(autenticacao.getName(), id, requisicao));
    }

    /**
     * Exclui um cartão do usuário autenticado.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param id Id do cartão
     * @return Resposta vazia com status 204
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> excluirCartao(Authentication autenticacao, @PathVariable Long id) {
        servicoCartao.excluirCartao(autenticacao.getName(), id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Lista os pagamentos de fatura feitos num período, pro extrato da conta que pagou.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param inicio Data inicial (AAAA-MM-DD), inclusive
     * @param fim Data final (AAAA-MM-DD), inclusive
     * @param contaId Conta do pagamento (opcional)
     * @return Pagamentos do período
     */
    @GetMapping("/pagamentos")
    public ResponseEntity<List<RespostaPagamentoFatura>> listarPagamentos(
            Authentication autenticacao,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) Long contaId) {
        return ResponseEntity.ok(servicoFatura.listarPagamentos(autenticacao.getName(), inicio, fim, contaId));
    }

    /**
     * Lista as faturas de um cartão, com total, situação e pagamento.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param id Id do cartão
     * @return Faturas do cartão, da mais antiga pra mais nova
     */
    @GetMapping("/{id}/faturas")
    public ResponseEntity<List<RespostaFatura>> listarFaturas(Authentication autenticacao, @PathVariable Long id) {
        return ResponseEntity.ok(servicoFatura.listarFaturas(autenticacao.getName(), id));
    }

    /**
     * Paga uma fatura fechada do cartão, descontando as compras dela do saldo da conta escolhida.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param id Id do cartão
     * @param vencimento Vencimento da fatura (AAAA-MM-DD)
     * @param requisicao Conta e data do pagamento
     * @return Fatura paga
     */
    @PostMapping("/{id}/faturas/{vencimento}/pagamento")
    public ResponseEntity<RespostaFatura> pagarFatura(Authentication autenticacao,
                                                      @PathVariable Long id,
                                                      @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate vencimento,
                                                      @Valid @RequestBody RequisicaoPagamentoFatura requisicao) {
        return ResponseEntity.ok(servicoFatura.pagarFatura(autenticacao.getName(), id, vencimento, requisicao));
    }

    /**
     * Desfaz o pagamento de uma fatura.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param id Id do cartão
     * @param vencimento Vencimento da fatura (AAAA-MM-DD)
     * @return 204 sem corpo
     */
    @DeleteMapping("/{id}/faturas/{vencimento}/pagamento")
    public ResponseEntity<Void> desfazerPagamento(Authentication autenticacao,
                                                  @PathVariable Long id,
                                                  @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate vencimento) {
        servicoFatura.desfazerPagamento(autenticacao.getName(), id, vencimento);
        return ResponseEntity.noContent().build();
    }
}
