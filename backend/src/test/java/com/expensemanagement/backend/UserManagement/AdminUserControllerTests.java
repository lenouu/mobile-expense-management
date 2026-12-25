package com.expensemanagement.backend.UserManagement;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import com.expensemanagement.backend.Regression.ApiTestSupport;

/** The administrator's user list: finding accounts, suspending them and changing their role. */
class AdminUserControllerTests extends ApiTestSupport {

	private static final String USERS = "/api/admin/users";

	@Test
	void anAccountIsFoundByItsNameItsUsernameOrItsId() throws Exception {
		Account admin = admin();
		Account account = newAccount();
		get(admin, USERS + "/search?name=" + account.userName().toUpperCase()).andExpect(status().isOk())
			.andExpect(jsonPath("$.data", hasSize(1)))
			.andExpect(jsonPath("$.data[0].id").value(account.id().toString()))
			// The registration charts are drawn from this date.
			.andExpect(jsonPath("$.data[0].createdAt").isNotEmpty());
		get(admin, USERS + "/by-username/" + account.userName())
			.andExpect(jsonPath("$.email").value(account.email()))
			.andExpect(jsonPath("$.passwordHash").doesNotExist());
		get(admin, USERS + "/" + account.id()).andExpect(jsonPath("$.userName").value(account.userName()));
		get(admin, USERS + "/" + UNKNOWN_ID).andExpect(status().isNotFound());
		get(admin, USERS + "/abc").andExpect(status().isBadRequest());
	}

	@Test
	void theListIsPagedAndFilteredByStatus() throws Exception {
		Account admin = admin();
		get(admin, USERS + "?size=2").andExpect(status().isOk()).andExpect(jsonPath("$.data", hasSize(2)));
		get(admin, USERS + "?status=ACTIVE&size=100")
			.andExpect(jsonPath("$.data[*].status", everyItem(is("ACTIVE"))));
		get(admin, USERS + "?status=NOPE").andExpect(status().isBadRequest());
		get(admin, USERS + "?sort=nope").andExpect(status().isBadRequest());
	}

	@Test
	void aSuspendedAccountCannotSignInUntilItIsReinstated() throws Exception {
		Account admin = admin();
		Account account = newAccount();
		changeStatus(admin, account, "SUSPENDED").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("SUSPENDED"));
		login(account.userName(), PASSWORD).andExpect(status().isUnprocessableEntity());
		get(admin, USERS + "?status=SUSPENDED&size=100")
			.andExpect(jsonPath("$.data[*].id", hasItem(account.id().toString())));

		changeStatus(admin, account, "ACTIVE").andExpect(status().isOk());
		login(account.userName(), PASSWORD).andExpect(status().isOk());
		get(admin, USERS + "?status=SUSPENDED&size=100")
			.andExpect(jsonPath("$.data[*].id", not(hasItem(account.id().toString()))));
	}

	@Test
	void aPromotedUserGetsAdminRightsAtTheNextSignIn() throws Exception {
		Account account = newAccount();
		get(account, USERS).andExpect(status().isForbidden());
		changeType(admin(), account.id().toString(), "ADMIN").andExpect(status().isOk());
		get(signIn(account.userName()), USERS).andExpect(status().isOk());
		changeType(admin(), account.id().toString(), "USER").andExpect(status().isOk());
		get(signIn(account.userName()), USERS).andExpect(status().isForbidden());
	}

	@Test
	void theLastAdministratorCannotBeDemoted() throws Exception {
		Account admin = admin();
		List<String> others = read(get(admin, USERS + "?size=100"),
				"$.data[?(@.type == 'ADMIN' && @.id != '" + admin.id() + "')].id");
		try {
			for (String id : others) {
				changeType(admin, id, "USER").andExpect(status().isOk());
			}
			changeType(admin, admin.id().toString(), "USER").andExpect(status().isUnprocessableEntity());
		}
		finally {
			for (String id : others) {
				changeType(admin, id, "ADMIN");
			}
		}
	}

	private ResultActions changeStatus(Account admin, Account account, String status)
			throws Exception {
		return patch(admin, USERS + "/" + account.id() + "/status", "{\"status\":\"" + status + "\"}");
	}

	private ResultActions changeType(Account admin, String id, String type)
			throws Exception {
		return patch(admin, USERS + "/" + id + "/type", "{\"type\":\"" + type + "\"}");
	}

}
