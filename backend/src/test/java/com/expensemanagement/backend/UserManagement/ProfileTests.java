package com.expensemanagement.backend.UserManagement;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import com.expensemanagement.backend.Regression.ApiTestSupport;

/** The signed-in user's own account: profile, base currency, password and deletion. */
class ProfileTests extends ApiTestSupport {

	private static final String ME = "/api/users/me";

	@Test
	void onlyTheFieldsSentAreChangedAndPrivilegesNeverAre() throws Exception {
		Account account = newAccount();
		patch(account, ME, "{\"firstName\":\"Dred\",\"type\":\"ADMIN\",\"status\":\"SUSPENDED\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.firstName").value("Dred"))
			.andExpect(jsonPath("$.lastName").value("User"))
			.andExpect(jsonPath("$.userName").value(account.userName()))
			.andExpect(jsonPath("$.type").value("USER"))
			.andExpect(jsonPath("$.status").value("ACTIVE"));
	}

	@Test
	void aTakenUsernameIsRefusedInAnyCase() throws Exception {
		Account account = newAccount();
		Account other = newAccount();
		rename(account, other.userName()).andExpect(status().isConflict());
		rename(account, other.userName().toUpperCase(Locale.ROOT)).andExpect(status().isConflict());
		// Changing only the case of one's own name is allowed.
		rename(account, account.userName().toUpperCase(Locale.ROOT)).andExpect(status().isOk());
	}

	/** A deleted account keeps its username, so taking it is a conflict like any other. */
	@Test
	void aDeletedAccountsUsernameStaysReserved() throws Exception {
		Account deleted = newAccount();
		delete(deleted, ME, "{\"password\":\"" + PASSWORD + "\"}").andExpect(status().isNoContent());
		rename(newAccount(), deleted.userName()).andExpect(status().isConflict());
	}

	@Test
	void theBaseCurrencyCanChangeOnlyBeforeAnyAmountIsRecorded() throws Exception {
		Account fresh = newAccount();
		currency(fresh, "eur").andExpect(status().isOk()).andExpect(jsonPath("$.baseCurrency").value("EUR"));
		currency(fresh, "EURO").andExpect(status().isBadRequest());

		Account spender = newAccount();
		create(spender, "/api/expenses", expense("500", LocalDate.now(), categoryId(spender, "Transport"), null));
		currency(spender, "EUR").andExpect(status().isUnprocessableEntity());
		currency(spender, "XAF").andExpect(status().isOk());

		// Income alone counts too: 350 000 XAF must not turn into 350 000 EUR.
		Account earner = newAccount();
		create(earner, "/api/incomes", income("350000", LocalDate.now(), "Salary"));
		currency(earner, "EUR").andExpect(status().isUnprocessableEntity());
	}

	@Test
	void changingThePasswordNeedsTheCurrentOneAndAMatchingConfirmation() throws Exception {
		Account account = newAccount();
		String next = "Different456!";
		password(account, "WrongPassword1!", next, next).andExpect(status().isUnauthorized());
		password(account, PASSWORD, next, "Other456!").andExpect(status().isUnprocessableEntity());
		password(account, PASSWORD, "short", "short").andExpect(status().isBadRequest());
		password(account, PASSWORD, "a".repeat(80), "a".repeat(80)).andExpect(status().isBadRequest());
		login(account.userName(), PASSWORD).andExpect(status().isOk());

		password(account, PASSWORD, next, next).andExpect(status().isNoContent());
		login(account.userName(), PASSWORD).andExpect(status().isUnauthorized());
		login(account.userName(), next).andExpect(status().isOk());
	}

	@Test
	void deletingTheAccountNeedsThePasswordAndEndsSignIn() throws Exception {
		Account account = newAccount();
		delete(account, ME, "{\"password\":\"WrongPassword1!\"}").andExpect(status().isUnauthorized());
		login(account.userName(), PASSWORD).andExpect(status().isOk());

		delete(account, ME, "{\"password\":\"" + PASSWORD + "\"}").andExpect(status().isNoContent());
		login(account.userName(), PASSWORD).andExpect(status().isUnprocessableEntity());
	}

	private ResultActions rename(Account account, String name)
			throws Exception {
		return patch(account, ME, "{\"userName\":\"" + name + "\"}");
	}

	private ResultActions currency(Account account, String code)
			throws Exception {
		return patch(account, ME, "{\"baseCurrency\":\"" + code + "\"}");
	}

	private ResultActions password(Account account, String old, String next,
			String confirmation) throws Exception {
		return put(account, ME + "/password", "{\"oldPassword\":\"" + old + "\",\"newPassword\":\"" + next
				+ "\",\"confirmNewPassword\":\"" + confirmation + "\"}");
	}

}
