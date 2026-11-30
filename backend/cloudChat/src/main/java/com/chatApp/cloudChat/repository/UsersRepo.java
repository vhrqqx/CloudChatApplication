package com.chatApp.cloudChat.repository;

import com.chatApp.cloudChat.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UsersRepo extends JpaRepository<User, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from User u where u.id = :id")
    Optional<User> locked(@org.springframework.data.repository.query.Param("id") Long id);

    Optional<User> findByUserEmail(String email);
    boolean existsByUserEmail(String email);
    boolean existsByUsername(String username);
    boolean existsByUserEmailAndIsDeletedFalse(String email);
    Optional<User> findByIdAndIsDeletedFalse(Long id);
    Optional<User> findByUserEmailAndIsDeletedFalse(String email);
    Page<User> findAllByIsDeletedFalse(Pageable pagable);
}
