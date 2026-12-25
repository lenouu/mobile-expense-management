package com.expensemanagement.backend.UserManagement.Services.ServiceImplements;

import java.util.Locale;
import java.util.UUID;
import com.expensemanagement.backend.CategoryManagement.Services.ServiceInterface.UserCategoryService;
import com.expensemanagement.backend.Exceptions.DuplicateResourceException;
import com.expensemanagement.backend.Exceptions.InvalidCredentialsException;
import com.expensemanagement.backend.Exceptions.OperationNotAllowedException;
import com.expensemanagement.backend.Exceptions.ResourceNotFoundException;
import com.expensemanagement.backend.IncomeManagement.Services.ServiceInterface.IncomeService;
import com.expensemanagement.backend.IncomeManagement.Services.ServiceInterface.IncomeSourceService;
import com.expensemanagement.backend.ExpenseManagement.Services.ServiceInterface.ExpenseService;
import com.expensemanagement.backend.UserManagement.Dtos.DtoRequests.UserRequests;
import com.expensemanagement.backend.UserManagement.Dtos.DtoResponses.UserResponses;
import com.expensemanagement.backend.UserManagement.Entities.User;
import com.expensemanagement.backend.UserManagement.Enums.UserAccountState;
import com.expensemanagement.backend.UserManagement.Enums.UserType;
import com.expensemanagement.backend.UserManagement.Mappers.UserMappers;
import com.expensemanagement.backend.UserManagement.Repositories.UserRepository;
import com.expensemanagement.backend.UserManagement.Services.ServiceInterface.UserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * User management.
 *
 * <p>{@code readOnly = true} at class level is a safety net: it makes Hibernate skip dirty
 * checking on read paths, and write methods opt out individually with {@code @Transactional}.
 * A write method that forgets to opt out will not silently flush a change.
 *
 * <p>RBAC is enforced here with {@code @PreAuthorize}, in addition to the URL rules in
 * {@code SecurityConfig}. Both layers exist on purpose: URL rules are easy to audit in one
 * place, method rules cannot be bypassed by adding a new route that forgets the matcher.
 */
@Service
@Transactional(readOnly = true)
@Slf4j
public class UserServiceImpl implements UserService
{
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserCategoryService userCategoryService;
    private final IncomeSourceService incomeSourceService;
    private final ExpenseService expenseService;
    private final IncomeService incomeService;

    public UserServiceImpl(UserRepository userRepository, PasswordEncoder passwordEncoder,
                           UserCategoryService userCategoryService,
                           IncomeSourceService incomeSourceService, ExpenseService expenseService,
                           IncomeService incomeService)
    {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.userCategoryService = userCategoryService;
        this.incomeSourceService = incomeSourceService;
        this.expenseService = expenseService;
        this.incomeService = incomeService;
    }

    // ------------------------------------------------------------------
    // Registration and authentication
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public UserResponses.Details createAccount(UserRequests.CreateAccount request)
    {
        // Check before insert so the caller gets a clean 409 instead of a unique-constraint
        // violation surfacing as a 500.
        if (userRepository.existsByUserNameIgnoreCase(request.getUserName()))
        {
            throw new DuplicateResourceException("Username '" + request.getUserName() + "' is already taken");
        }
        if (userRepository.existsByEmailIgnoreCase(request.getEmail()))
        {
            throw new DuplicateResourceException("Email '" + request.getEmail() + "' is already registered");
        }

        User user = UserMappers.toEntity(request);

        // The mapper leaves passwordHash null on purpose - hashing is a security decision, and
        // this is the only place with an encoder. Forgetting this line fails loudly on insert.
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));

        // Registration policy: a new account is usable straight away, so it is created ACTIVE.
        //
        // The entity's @PrePersist backstop still defaults to PENDING, and that stays on
        // purpose - it fails closed for any future creation path that forgets to state its
        // intent, whereas this path states it explicitly right here.
        //
        // Trade-off: with no email-verification step, anyone who can reach this endpoint gets a
        // working account immediately. To go back to admin approval, change this to PENDING and
        // activate accounts via PATCH /api/admin/users/{id}/status.
        //
        // type is deliberately still left unset, so @PrePersist assigns USER. CreateAccount has
        // no status or type field, so a client can neither pick its own privilege nor reach this
        // line with request data.
        user.setStatus(UserAccountState.ACTIVE);

        User saved = userRepository.save(user);

        // S2-TECH-1: the new account starts with its own copy of the active default
        // categories. Same transaction as the insert above, so it is all or nothing.
        userCategoryService.provisionDefaults(saved);

        // Income sources too: the source is required on an income entry, so an empty list would
        // leave a new account unable to record any money coming in.
        incomeSourceService.provisionDefaults(saved);

        log.info("Registered account id={} username={}", saved.getId(), saved.getUserName());
        return UserMappers.toDetails(saved);
    }

    @Override
    public UserResponses.Details authenticate(UserRequests.Authenticate request)
    {
        String identifier = request.getUsernameOrEmail();

        // The derived query takes two parameters (one for userName, one for email), so the
        // single identifier from the login form is passed twice.
        User user = userRepository.findByUserNameOrEmail(identifier)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid username/email or password"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash()))
        {
            // Identical message to the branch above, on purpose: saying "no such user" versus
            // "wrong password" lets an attacker enumerate valid accounts.
            throw new InvalidCredentialsException("Invalid username/email or password");
        }

        // Checked after the password so this detail is only revealed to someone who already
        // proved they own the account.
        if (user.getStatus() != UserAccountState.ACTIVE)
        {
            throw new OperationNotAllowedException("Account is " + user.getStatus() + " and cannot sign in");
        }

        return UserMappers.toDetails(user);
    }

    // ------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------

    @Override
    public UserResponses.Details findById(UUID id)
    {
        return UserMappers.toDetails(getUserOrThrow(id));
    }

    @Override
    public UserResponses.Details findByUserName(String userName)
    {
        return userRepository.findByUserName(userName)
                .map(UserMappers::toDetails)
                .orElseThrow(() -> new ResourceNotFoundException("No user with username '" + userName + "'"));
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    public Page<UserResponses.Summary> findAll(Pageable pageable)
    {
        return UserMappers.toSummaryPage(userRepository.findAll(pageable));
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    public Page<UserResponses.Summary> findAllByStatus(UserAccountState status, Pageable pageable)
    {
        return UserMappers.toSummaryPage(userRepository.findAllByStatus(status, pageable));
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    public Page<UserResponses.Summary> searchByName(String name, Pageable pageable)
    {
        // One search box feeds both name fields and the username. The username matters: names are
        // optional, and a LIKE against a null column never matches, so a nameless account could
        // otherwise not be found at all.
        return UserMappers.toSummaryPage(
                userRepository.findByFirstNameContainingIgnoreCaseOrLastNameContainingIgnoreCaseOrUserNameContainingIgnoreCase(
                        name, name, name, pageable));
    }

    // ------------------------------------------------------------------
    // Self-service profile and credentials
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public UserResponses.Details updateAccount(UUID id, UserRequests.UpdateAccount request)
    {
        User user = getUserOrThrow(id);

        // Only re-check uniqueness when the username actually changes, and skip soft-deleted
        // accounts so someone who deleted an account does not block the name forever.
        if (StringUtils.hasText(request.getUserName())
                && !request.getUserName().equalsIgnoreCase(user.getUserName())
                && userRepository.existsByUserNameIgnoreCase(request.getUserName()))
        {
            throw new DuplicateResourceException("Username '" + request.getUserName() + "' is already taken");
        }

        // The base currency is handled here rather than in the mapper because it carries a rule:
        // amounts already recorded are in the old unit, and nothing converts them.
        if (StringUtils.hasText(request.getBaseCurrency()))
        {
            String next = request.getBaseCurrency().trim().toUpperCase(Locale.ROOT);
            if (!next.equals(user.getBaseCurrency()))
            {
                if (expenseService.hasAny(id) || incomeService.hasAny(id))
                {
                    throw new OperationNotAllowedException("Amounts are already recorded in "
                            + user.getBaseCurrency() + ", and there is no rate to convert them. "
                            + "Set the base currency before recording income or expenses.");
                }
                user.setBaseCurrency(next);
            }
        }

        // applyUpdate only touches non-null fields, so this is a PATCH, not a replace.
        UserMappers.applyUpdate(user, request);
        return UserMappers.toDetails(userRepository.save(user));
    }

    @Override
    @Transactional
    public void changePassword(UUID id, UserRequests.ChangePassword request)
    {
        User user = getUserOrThrow(id);

        // Requiring the current password is what stops a stolen token alone from locking the
        // real owner out of their own account.
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash()))
        {
            throw new InvalidCredentialsException("Current password is incorrect");
        }

        // A cross-field rule the field annotations cannot express.
        if (!request.getNewPassword().equals(request.getConfirmNewPassword()))
        {
            throw new OperationNotAllowedException("New password and confirmation do not match");
        }

        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);

        log.info("Password changed for user id={}", id);
    }

    // ------------------------------------------------------------------
    // Lifecycle and privilege (admin only)
    // ------------------------------------------------------------------

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponses.Details updateStatus(UUID id, UserRequests.UpdateAccountStatus request)
    {
        User user = getUserOrThrow(id);
        UserMappers.applyStatus(user, request);

        User saved = userRepository.save(user);

        // UpdateAccountStatus.reason has no column on User, so it is logged rather than
        // silently dropped. Move it to an audit table if it needs to be queryable.
        log.info("Admin changed status of user id={} to {} (reason: {})",
                id, saved.getStatus(), request.getReason());

        return UserMappers.toDetails(saved);
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponses.Details changeType(UUID id, UserType type)
    {
        User user = getUserOrThrow(id);

        // Without this guard, an admin demoting themselves - or the only other admin - locks
        // everyone out of administration permanently, with no way back in through the API.
        if (user.getType() == UserType.ADMIN
                && type != UserType.ADMIN
                && userRepository.countByType(UserType.ADMIN) <= 1)
        {
            throw new OperationNotAllowedException("Cannot demote the last remaining admin");
        }

        user.setType(type);
        User saved = userRepository.save(user);

        log.info("Admin changed type of user id={} to {}", id, type);
        return UserMappers.toDetails(saved);
    }

    @Override
    @Transactional
    public void deleteAccount(UUID id, UserRequests.DeleteAccount request)
    {
        User user = getUserOrThrow(id);

        // Re-authentication guard: a destructive action should not be triggerable by anyone
        // who merely holds an unlocked device with a live session.
        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash()))
        {
            throw new InvalidCredentialsException("Password is incorrect");
        }

        // Soft delete: the row survives so the audit trail and createdAt are preserved.
        UserMappers.applyDeletion(user);
        userRepository.save(user);

        log.info("User id={} soft-deleted (reason: {})", id, request.getReason());
    }

    // ------------------------------------------------------------------

    private User getUserOrThrow(UUID id)
    {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("No user with id " + id));
    }
}
