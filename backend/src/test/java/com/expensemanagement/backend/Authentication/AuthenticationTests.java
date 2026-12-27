package com.expensemanagement.backend.Authentication;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.expensemanagement.backend.Regression.ApiTestSupport;

/** Registration, sign-in and what a token is worth. */
class AuthenticationTests extends ApiTestSupport {

	@Test
	void aNewAccountIsAnActiveUserWhateverTheRequestAsksFor() throws Exception {
		String name = uniqueName();
		post(null, "/api/auth/register", "{\"userName\":\"" + name + "\",\"email\":\"" + name
				+ "@example.com\",\"password\":\"" + PASSWORD + "\",\"type\":\"ADMIN\",\"status\":\"SUSPENDED\"}")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.type").value("USER"))
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.password").doesNotExist())
			.andExpect(jsonPath("$.passwordHash").doesNotExist());
	}

	@Test
	void aUsernameOrEmailAlreadyInUseIsRefusedWhateverItsCase() throws Exception {
		Account account = newAccount();
		register(account.userName().toUpperCase(Locale.ROOT), uniqueName() + "@example.com", PASSWORD)
			.andExpect(status().isConflict());
		register(uniqueName(), account.email().toUpperCase(Locale.ROOT), PASSWORD).andExpect(status().isConflict());
	}

	@Test
	void invalidRegistrationsNameTheFieldAtFault() throws Exception {
		register("", "not-an-email", "short")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("validation_failed"))
			.andExpect(jsonPath("$.fields.userName").exists())
			.andExpect(jsonPath("$.fields.email").exists())
			.andExpect(jsonPath("$.fields.password").exists());
	}

	/** BCrypt reads 72 bytes at most: a longer password has to be a clear refusal, not a crash. */
	@Test
	void aPasswordTooLongToHashIsRefused() throws Exception {
		String name = uniqueName();
		register(name, name + "@example.com", "a".repeat(80)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.password").exists());
		// 40 characters, but 80 bytes.
		register(name, name + "@example.com", "é".repeat(40)).andExpect(status().isBadRequest());
		register(name, name + "@example.com", "a".repeat(72)).andExpect(status().isCreated());
		login(name, "a".repeat(72)).andExpect(status().isOk());
	}

	@Test
	void signingInAcceptsTheUsernameOrTheEmailInAnyCase() throws Exception {
		Account account = newAccount();
		for (String identifier : new String[] { account.userName(), account.email(),
				account.userName().toUpperCase(Locale.ROOT), account.email().toUpperCase(Locale.ROOT) }) {
			login(identifier, PASSWORD).andExpect(status().isOk())
				.andExpect(jsonPath("$.user.id").value(account.id().toString()));
		}
	}

	@Test
	void aWrongPasswordAndAnUnknownAccountGetTheSameAnswer() throws Exception {
		String message = "Invalid username/email or password";
		login(newAccount().userName(), "WrongPassword1!").andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.message").value(message));
		login("nobody.at.all", PASSWORD).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.message").value(message));
	}

	/** A username may look like an email, so it must not get in the way of that email's owner. */
	@Test
	void aUsernameCopiedFromSomeonesEmailDoesNotLockThemOut() throws Exception {
		Account account = newAccount();
		register(account.email(), uniqueName() + "@example.com", PASSWORD).andExpect(status().isCreated());
		login(account.email(), PASSWORD).andExpect(status().isOk())
			.andExpect(jsonPath("$.user.id").value(account.id().toString()));
	}

	@Test
	void aChangedTokenIsRefused() throws Exception {
		Account account = newAccount();
		String[] parts = account.token().split("\\.");
		String forged = parts[0] + "." + parts[1] + "." + new StringBuilder(parts[2]).reverse();
		get(new Account(account.id(), account.userName(), forged), "/api/users/me")
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("unauthorized"));
	}

}
