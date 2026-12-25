package com.expensemanagement.backend.IncomeManagement;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.expensemanagement.backend.Regression.ApiTestSupport;

/** Income sources: the starting set, the user's own, and the ones that are in use. */
class IncomeSourceTests extends ApiTestSupport {

	private static final String SOURCES = "/api/income-sources";

	@Test
	void aNewAccountStartsWithTheDefaultSourcesInAlphabeticalOrder() throws Exception {
		get(newAccount(), SOURCES).andExpect(status().isOk())
			.andExpect(jsonPath("$.total").value(5))
			.andExpect(jsonPath("$.items[*].name",
					contains("Freelance", "Gift", "Other income", "Refund", "Salary")));
	}

	@Test
	void aSourceCanBeCreatedRenamedAndDeleted() throws Exception {
		Account account = newAccount();
		String id = create(account, SOURCES, "{\"name\":\"  Rent  \"}");
		get(account, SOURCES).andExpect(jsonPath("$.items[*].name", hasItem("Rent")));

		put(account, SOURCES + "/" + id, "{\"name\":\"Flat rent\",\"color\":\"#112233\"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Flat rent"))
			.andExpect(jsonPath("$.color").value("#112233"));

		delete(account, SOURCES + "/" + id, null).andExpect(status().isNoContent());
		get(account, SOURCES).andExpect(jsonPath("$.items[*].name", not(hasItem("Flat rent"))));
	}

	@Test
	void namesAreRequiredAndUniqueWhateverTheirCase() throws Exception {
		Account account = newAccount();
		post(account, SOURCES, "{\"name\":\"salary\"}").andExpect(status().isConflict());
		post(account, SOURCES, "{\"name\":\" \"}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.fields.name").exists());
		String id = create(account, SOURCES, "{\"name\":\"Rent\"}");
		put(account, SOURCES + "/" + id, "{\"name\":\"GIFT\"}").andExpect(status().isConflict());
		put(account, SOURCES + "/" + id, "{\"name\":\"RENT\"}").andExpect(status().isOk());
	}

	@Test
	void aSourceInUseIsKeptUntilItsIncomeIsGone() throws Exception {
		Account account = newAccount();
		String id = create(account, SOURCES, "{\"name\":\"Rent\"}");
		String income = create(account, "/api/incomes", income("50000", LocalDate.now(), "Rent"));

		delete(account, SOURCES + "/" + id, null).andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.message").value(containsString("1 income entry uses Rent")));
		delete(account, "/api/incomes/" + income, null).andExpect(status().isNoContent());
		delete(account, SOURCES + "/" + id, null).andExpect(status().isNoContent());
	}

}
