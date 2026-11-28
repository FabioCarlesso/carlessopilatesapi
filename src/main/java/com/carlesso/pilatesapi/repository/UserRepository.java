package com.carlesso.pilatesapi.repository;

import com.carlesso.pilatesapi.entity.User;
import com.carlesso.pilatesapi.entity.enums.Role;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    /** Listagem administrativa: traz o profissional vinculado (#255) junto, sem uma consulta por usuário. */
    @Override
    @EntityGraph(attributePaths = "profissional")
    Page<User> findAll(Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.email = :email")
    Optional<User> findByEmailForUpdate(@Param("email") String email);

    boolean existsByEmail(String email);

    boolean existsByEmailAndIdNot(String email, Long id);

    /** {@code id} nulo (usuário ainda não salvo) conta qualquer usuário vinculado. */
    @Query("select count(u) > 0 from User u where u.profissional.id = :profissionalId and (:id is null or u.id <> :id)")
    boolean existsByProfissionalIdAndIdNot(@Param("profissionalId") Long profissionalId, @Param("id") Long id);

    @Query("select count(u) from User u where :role member of u.roles and u.ativo = true")
    long countActiveByRole(@Param("role") Role role);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where :role member of u.roles and u.ativo = true")
    List<User> findActiveByRoleForUpdate(@Param("role") Role role);
}
