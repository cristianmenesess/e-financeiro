package com.efinanceiro.repositorio;

import com.efinanceiro.dominio.Orcamento;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RepositorioOrcamento extends JpaRepository<Orcamento, Long> {

    /**
     * Lista os orçamentos de um usuário, já com a categoria.
     *
     * @param usuarioId Id do usuário
     * @return Orçamentos do usuário
     */
    @EntityGraph(attributePaths = {"categoria"})
    List<Orcamento> findByUsuarioId(Long usuarioId);

    /**
     * Busca um orçamento pelo id, garantindo que é do usuário.
     *
     * @param id Id do orçamento
     * @param usuarioId Id do usuário
     * @return Orçamento, se existir e for do usuário
     */
    @EntityGraph(attributePaths = {"categoria"})
    Optional<Orcamento> findByIdAndUsuarioId(Long id, Long usuarioId);

    /**
     * Verifica se o usuário já tem orçamento para a categoria.
     *
     * @param usuarioId Id do usuário
     * @param categoriaId Id da categoria
     * @return true se já existir
     */
    boolean existsByUsuarioIdAndCategoriaId(Long usuarioId, Long categoriaId);

    /**
     * Apaga todos os orçamentos de um usuário, num único DELETE — usado na exclusão do cadastro.
     *
     * @param usuarioId Id do usuário
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from Orcamento o where o.usuario.id = :usuarioId")
    void deleteByUsuarioId(@Param("usuarioId") Long usuarioId);
}
