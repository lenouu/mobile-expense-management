package com.expensemanagement.backend.Regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Who may call what, checked over every endpoint the application really has. A new endpoint is
 * covered the day it is added, without touching this file.
 */
class AccessRulesTests extends ApiTestSupport {

	private static final Set<String> PUBLIC = Set.of("POST /api/auth/register", "POST /api/auth/login",
			"POST /api/auth/password/forgot", "POST /api/auth/password/reset", "GET /api/avatars/{file:.+}");

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping mappings;

	private record Endpoint(HttpMethod method, String pattern) {
		String path() {
			return pattern.replaceAll("\\{[^}]+}", UNKNOWN_ID);
		}

		@Override
		public String toString() {
			return method + " " + pattern;
		}
	}

	@Test
	void everyEndpointExceptTheKnownPublicOnesNeedsAToken() throws Exception {
		List<String> open = new ArrayList<>();
		for (Endpoint endpoint : endpoints()) {
			if (!PUBLIC.contains(endpoint.toString()) && statusOf(null, endpoint) != 401) {
				open.add(endpoint.toString());
			}
		}
		assertThat(open).isEmpty();
	}

	@Test
	void everyAdminEndpointRefusesANormalUser() throws Exception {
		Account user = newAccount();
		List<Endpoint> admin = endpoints().stream().filter(e -> e.pattern().startsWith("/api/admin")).toList();
		assertThat(admin).hasSizeGreaterThan(5);
		List<String> open = new ArrayList<>();
		for (Endpoint endpoint : admin) {
			if (statusOf(user, endpoint) != 403) {
				open.add(endpoint.toString());
			}
		}
		assertThat(open).isEmpty();
	}

	/** Knowing an id is not enough: someone else's record is "not found", and it is left untouched. */
	@Test
	void anotherUsersRecordsCannotBeReadChangedOrDeleted() throws Exception {
		LocalDate today = LocalDate.now();
		Account owner = newAccount();
		Account intruder = newAccount();
		String category = categoryId(owner, "Transport");
		String budget = create(owner, "/api/budgets", budget(today));
		String expense = create(owner, "/api/expenses", expense("9000", today, category, budget));
		String income = create(owner, "/api/incomes", income("350000", today, "Salary"));
		String source = create(owner, "/api/income-sources", "{\"name\":\"Rent\"}");
		String ownCategory = categoryId(intruder, "Transport");

		List<Object[]> attempts = List.of(new Object[] { HttpMethod.GET, "/api/expenses/" + expense, null },
				new Object[] { HttpMethod.PUT, "/api/expenses/" + expense, expense("1", today, ownCategory, null) },
				new Object[] { HttpMethod.DELETE, "/api/expenses/" + expense, null },
				new Object[] { HttpMethod.GET, "/api/incomes/" + income, null },
				new Object[] { HttpMethod.PUT, "/api/incomes/" + income, income("1", today, "Salary") },
				new Object[] { HttpMethod.DELETE, "/api/incomes/" + income, null },
				new Object[] { HttpMethod.GET, "/api/budgets/" + budget, null },
				new Object[] { HttpMethod.GET, "/api/budgets/" + budget + "/expenses", null },
				new Object[] { HttpMethod.PUT, "/api/budgets/" + budget, "{\"overallAmount\":1}" },
				new Object[] { HttpMethod.DELETE, "/api/budgets/" + budget, null },
				new Object[] { HttpMethod.PUT, "/api/categories/" + category, "{\"name\":\"Mine now\"}" },
				new Object[] { HttpMethod.DELETE, "/api/categories/" + category, null },
				new Object[] { HttpMethod.PUT, "/api/income-sources/" + source, "{\"name\":\"Mine now\"}" },
				new Object[] { HttpMethod.DELETE, "/api/income-sources/" + source, null });

		List<String> allowed = new ArrayList<>();
		for (Object[] attempt : attempts) {
			int status = call(intruder, (HttpMethod) attempt[0], (String) attempt[1], (String) attempt[2]).andReturn()
				.getResponse()
				.getStatus();
			if (status != 404) {
				allowed.add(attempt[0] + " " + attempt[1] + " -> " + status);
			}
		}
		assertThat(allowed).isEmpty();

		// Using them in one's own records is refused as well.
		post(intruder, "/api/expenses", expense("1", today, category, null)).andExpect(status().isBadRequest());
		post(intruder, "/api/expenses", expense("1", today, ownCategory, budget)).andExpect(status().isBadRequest());

		for (String path : List.of("/api/expenses/" + expense, "/api/incomes/" + income, "/api/budgets/" + budget)) {
			get(owner, path).andExpect(status().isOk());
		}
	}

	private static String budget(LocalDate today) {
		return "{\"startDate\":\"" + today + "\",\"endDate\":\"" + today.plusDays(29)
				+ "\",\"overallAmount\":280000}";
	}

	private int statusOf(Account account, Endpoint endpoint) throws Exception {
		return call(account, endpoint.method(), endpoint.path(), null).andReturn().getResponse().getStatus();
	}

	private List<Endpoint> endpoints() {
		List<Endpoint> endpoints = new ArrayList<>();
		mappings.getHandlerMethods().forEach((mapping, handler) -> {
			for (String pattern : mapping.getPatternValues()) {
				if (pattern.startsWith("/api/")) {
					for (RequestMethod method : mapping.getMethodsCondition().getMethods()) {
						endpoints.add(new Endpoint(method.asHttpMethod(), pattern));
					}
				}
			}
		});
		assertThat(endpoints).hasSizeGreaterThan(50);
		return endpoints;
	}

}
