package com.efinanceiro.repositorio;

import com.efinanceiro.dominio.Tag;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RepositorioTag extends JpaRepository<Tag, Long> {

    /**
     * Lista as tags de um usuário em ordem alfabética.
     *
     * @param usuarioId Id do usuário
     * @return Tags do usuário
     */
    List<Tag> findByUsuarioIdOrderByNomeAsc(Long usuarioId);

    /**
     * Busca as tags de um usuário com os nomes informados.
     *
     * @param usuarioId Id do usuário
     * @param nomes Nomes já normalizados
     * @return Tags encontradas
     */
    List<Tag> findByUsuarioIdAndNomeIn(Long usuarioId, Collection<String> nomes);

    /**
     * Busca uma tag pelo id, garantindo que é do usuário.
     *
     * @param id Id da tag
     * @param usuarioId Id do usuário
     * @return Tag, se existir e for do usuário
     */
    Optional<Tag> findByIdAndUsuarioId(Long id, Long usuarioId);

    /**
     * Apaga todas as tags de um usuário, num único DELETE — usado na exclusão do cadastro (as
     * ligações com transações somem junto, pela FK em cascata).
     *
     * @param usuarioId Id do usuário
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Tag t where t.usuario.id = :usuarioId")
    void deleteByUsuarioId(@Param("usuarioId") Long usuarioId);
}
