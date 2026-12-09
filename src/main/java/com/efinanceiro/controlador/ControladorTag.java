package com.efinanceiro.controlador;

import com.efinanceiro.dto.resposta.RespostaTag;
import com.efinanceiro.servico.ServicoTag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tags")
public class ControladorTag {

    private final ServicoTag servicoTag;

    public ControladorTag(ServicoTag servicoTag) {
        this.servicoTag = servicoTag;
    }

    /**
     * Lista as tags do usuário autenticado.
     *
     * @param autenticacao Autenticação do usuário atual
     * @return Tags em ordem alfabética
     */
    @GetMapping
    public ResponseEntity<List<RespostaTag>> listarTags(Authentication autenticacao) {
        return ResponseEntity.ok(servicoTag.listarTags(autenticacao.getName()));
    }

    /**
     * Exclui uma tag, tirando-a de todas as movimentações.
     *
     * @param autenticacao Autenticação do usuário atual
     * @param id Id da tag
     * @return 204 sem corpo
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> excluirTag(Authentication autenticacao, @PathVariable Long id) {
        servicoTag.excluirTag(autenticacao.getName(), id);
        return ResponseEntity.noContent().build();
    }
}
