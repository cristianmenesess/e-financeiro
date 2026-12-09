package com.efinanceiro.servico;

import com.efinanceiro.dominio.Tag;
import com.efinanceiro.dominio.Usuario;
import com.efinanceiro.dto.resposta.RespostaTag;
import com.efinanceiro.excecao.DadosInvalidosException;
import com.efinanceiro.excecao.RecursoNaoEncontradoException;
import com.efinanceiro.repositorio.RepositorioTag;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tags livres das transações. O nome é guardado normalizado (sem "#", minúsculas, espaços
 * simples), então "#Viagem" e "viagem" são a mesma tag.
 */
@Service
@Transactional
public class ServicoTag {

    private static final int TAMANHO_MAXIMO = 30;

    private final RepositorioTag repositorioTag;
    private final BuscadorRecursosDoUsuario buscadorRecursosDoUsuario;

    public ServicoTag(RepositorioTag repositorioTag, BuscadorRecursosDoUsuario buscadorRecursosDoUsuario) {
        this.repositorioTag = repositorioTag;
        this.buscadorRecursosDoUsuario = buscadorRecursosDoUsuario;
    }

    /**
     * Lista as tags do usuário autenticado em ordem alfabética.
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @return Tags do usuário
     */
    @Transactional(readOnly = true)
    public List<RespostaTag> listarTags(String emailUsuario) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);

        return repositorioTag.findByUsuarioIdOrderByNomeAsc(usuario.getId()).stream()
                .map(tag -> new RespostaTag(tag.getId(), tag.getNome()))
                .toList();
    }

    /**
     * Exclui uma tag do usuário; ela sai de todas as transações (a ligação cai junto, pela FK).
     *
     * @param emailUsuario E-mail do usuário autenticado
     * @param id Id da tag
     */
    public void excluirTag(String emailUsuario, Long id) {
        Usuario usuario = buscadorRecursosDoUsuario.buscarUsuario(emailUsuario);
        Tag tag = repositorioTag.findByIdAndUsuarioId(id, usuario.getId())
                .orElseThrow(() -> new RecursoNaoEncontradoException("Tag não encontrada"));

        repositorioTag.delete(tag);
    }

    /**
     * Transforma os nomes informados nas tags do usuário, criando as que ainda não existem.
     *
     * @param usuario Dono das tags
     * @param nomes Nomes como o usuário digitou (com ou sem "#"); nulo = nenhuma tag
     * @return Tags prontas pra ligar na transação
     */
    public Set<Tag> resolverTags(Usuario usuario, List<String> nomes) {
        if (nomes == null || nomes.isEmpty()) {
            return new HashSet<>();
        }

        Set<String> normalizados = nomes.stream()
                .map(ServicoTag::normalizar)
                .filter(nome -> !nome.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<Tag> tags = new HashSet<>(repositorioTag.findByUsuarioIdAndNomeIn(usuario.getId(), normalizados));
        Set<String> existentes = tags.stream().map(Tag::getNome).collect(Collectors.toSet());

        normalizados.stream()
                .filter(nome -> !existentes.contains(nome))
                .map(nome -> novaTag(usuario, nome))
                .map(repositorioTag::save)
                .forEach(tags::add);

        return tags;
    }

    /**
     * Normaliza o nome de uma tag: tira "#" do começo, espaços repetidos e deixa em minúsculas.
     *
     * @param nome Nome como o usuário digitou
     * @return Nome normalizado (vazio se não sobrar nada)
     */
    public static String normalizar(String nome) {
        String normalizado = (nome == null ? "" : nome).trim().replaceFirst("^#+", "").trim()
                .replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);

        if (normalizado.length() > TAMANHO_MAXIMO) {
            throw new DadosInvalidosException("Cada tag deve ter no máximo " + TAMANHO_MAXIMO + " caracteres");
        }

        return normalizado;
    }

    private Tag novaTag(Usuario usuario, String nome) {
        Tag tag = new Tag();
        tag.setUsuario(usuario);
        tag.setNome(nome);
        return tag;
    }

    /**
     * Nomes das tags em ordem alfabética, pra resposta.
     *
     * @param tags Tags da transação
     * @return Nomes ordenados
     */
    public static List<String> nomes(Set<Tag> tags) {
        return tags.stream().map(Tag::getNome).sorted().toList();
    }
}
