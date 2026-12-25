package com.expensemanagement.backend.UserManagement.Repositories;

import com.expensemanagement.backend.UserManagement.Entities.User;
import com.expensemanagement.backend.UserManagement.Enums.UserAccountState;
import com.expensemanagement.backend.UserManagement.Enums.UserType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID>
{
    // ---------------------------------------------------------------------
    // Authentication / login lookups
    // ---------------------------------------------------------------------

    /** Login by username. Unique column, so the result is at most one row. */
    Optional<User> findByUserName(String userName);

    /** Login by email. Unique column, so the result is at most one row. */
    Optional<User> findByEmail(String email);

    /**
     * The account behind what was typed in a "username or email" field, whatever its case.
     *
     * <p>The email is tried first: a username may be any text, including someone else's email
     * address, and that must never stand between the owner of the address and their account.
     */
    default Optional<User> findByUserNameOrEmail(String identifier)
    {
        return findByEmailIgnoreCase(identifier).or(() -> findByUserNameIgnoreCase(identifier));
    }

    /** Case-insensitive variants - emails and usernames are conceptually case-folded. */
    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findByUserNameIgnoreCase(String userName);

    // ---------------------------------------------------------------------
    // Registration / uniqueness checks
    // ---------------------------------------------------------------------
    // Prefer these over findBy...().isPresent(): they issue a cheap EXISTS
    // query instead of hydrating a whole entity.

    boolean existsByUserName(String userName);

    boolean existsByEmail(String email);

    boolean existsByUserNameIgnoreCase(String userName);

    boolean existsByEmailIgnoreCase(String email);

    // ---------------------------------------------------------------------
    // Status-scoped reads (the entity has a UserAccountState lifecycle:
    // PENDING, ACTIVE, SUSPENDED, DELETED)
    // ---------------------------------------------------------------------

    List<User> findAllByStatus(UserAccountState status);

//    List<User> findAll(Pageable pageable);

    Page<User> findAllByStatus(UserAccountState status, Pageable pageable);

    /** Excludes soft-deleted rows - the usual "list real users" query. */
    Page<User> findAllByStatusNot(UserAccountState status, Pageable pageable);

    long countByStatus(UserAccountState status);

    /** Used to refuse demoting the last remaining admin. */
    long countByType(UserType type);

    /** Guard for acting on a live user, e.g. suspend/activate. */
    Optional<User> findByIdAndStatus(UUID id, UserAccountState status);

    boolean existsByEmailAndStatusNot(String email, UserAccountState status);

    // ---------------------------------------------------------------------
    // Name search (admin / user directory screens)
    // ---------------------------------------------------------------------

    /**
     * The admin directory's search box: one term, matched against the name fields and the
     * username.
     *
     * <p>The username is included because first and last name are optional now, and a derived
     * query on them alone cannot match a NULL column - an account without a name would have been
     * unfindable by search.
     */
    Page<User> findByFirstNameContainingIgnoreCaseOrLastNameContainingIgnoreCaseOrUserNameContainingIgnoreCase(
            String firstName, String lastName, String userName, Pageable pageable);

    // ---------------------------------------------------------------------
    // Reporting / auditing
    // ---------------------------------------------------------------------

    List<User> findAllByCreatedAtBetween(LocalDateTime from, LocalDateTime to);

    long countByCreatedAtAfter(LocalDateTime from);

}
