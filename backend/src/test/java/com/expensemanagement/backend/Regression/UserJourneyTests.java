package com.expensemanagement.backend.Regression;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/**
 * One user through every sprint: income, a category, a budget, expenses, an SMS, corrections and
 * deletions. The same money is read by six different services, so after each step they all have to
 * give the same figures.
 */
class UserJourneyTests extends ApiTestSupport {

	private static final LocalDate TODAY = LocalDate.now();

	@Test
	void everyScreenAgreesAfterEachChange() throws Exception {
		Account user = newAccount();
		String period = read(get(user, "/api/periods/current").andExpect(status().isOk()), "$.id");
		figures(user, period, 0, 0);

		String salary = create(user, "/api/incomes", income("350000", TODAY, "Salary"));
		create(user, "/api/incomes", income("50000", TODAY, "Freelance"));
		figures(user, period, 400000, 0);

		String category = create(user, "/api/categories", "{\"name\":\"Football\",\"color\":\"#112233\"}");
		String budget = create(user, "/api/budgets",
				"{\"name\":\"My plan\",\"startDate\":\"" + TODAY + "\",\"endDate\":\"" + TODAY.plusDays(29)
						+ "\",\"overallAmount\":280000,\"allocations\":[{\"categoryId\":\"" + category
						+ "\",\"allocatedAmount\":50000}]}");
		String boots = create(user, "/api/expenses", expense("45000", TODAY, category, budget));
		String taxi = create(user, "/api/expenses", expense("2000", TODAY, categoryId(user, "Transport"), null));
		figures(user, period, 400000, 47000);
		budget(user, budget, 45000, 1);

		// An SMS counts for nothing until it is confirmed.
		String capture = create(user, "/api/captures/sms",
				"{\"text\":\"Y'ello! Vous avez payé 5 000 FCFA à ENEO. Frais: 100 FCFA. ID de transaction: 8945123301.\"}");
		figures(user, period, 400000, 47000);
		post(user, "/api/captures/" + capture + "/confirm", expense("5100", TODAY, category, budget))
			.andExpect(status().isOk());
		figures(user, period, 400000, 52100);
		budget(user, budget, 50100, 2);

		// Corrections: a new amount, and a taxi that moves into the budget.
		put(user, "/api/expenses/" + boots, expense("40000", TODAY, category, budget)).andExpect(status().isOk());
		put(user, "/api/expenses/" + taxi, expense("2000", TODAY, categoryId(user, "Transport"), budget))
			.andExpect(status().isOk());
		put(user, "/api/incomes/" + salary, income("360000", TODAY, "Salary")).andExpect(status().isOk());
		figures(user, period, 410000, 47100);
		budget(user, budget, 47100, 3);

		// Losing the salary turns the savings into a debt.
		delete(user, "/api/expenses/" + taxi, null).andExpect(status().isNoContent());
		delete(user, "/api/incomes/" + salary, null).andExpect(status().isNoContent());
		create(user, "/api/expenses", expense("30000", TODAY, categoryId(user, "Other"), null));
		figures(user, period, 50000, 75100);
		budget(user, budget, 45100, 2);
	}

	/** The totals, the dashboard, the savings and the report, for the current period. */
	private void figures(Account user, String period, int income, int expenses) throws Exception {
		int net = income - expenses;

		amount(get(user, "/api/incomes/total?periodId=" + period), "$.total.amount", income);
		amount(get(user, "/api/expenses/total"), "$.total.amount", expenses);

		ResultActions dashboard = get(user, "/api/analytics/summary?from=" + TODAY + "&to=" + TODAY);
		amount(dashboard, "$.current.income.amount", income);
		amount(dashboard, "$.current.expenses.amount", expenses);
		amount(dashboard, "$.current.net.amount", net);

		ResultActions savings = get(user, "/api/v1/analytics/savings?periodId=" + period);
		ResultActions report = get(user, "/api/reports");
		amount(savings, "$.totalIncome.amount", income);
		amount(savings, "$.totalExpenses.amount", expenses);
		amount(report, "$.summary.totalIncome.amount", income);
		amount(report, "$.summary.totalExpenses.amount", expenses);
		if (net > 0) {
			amount(savings, "$.savings.amount", net);
			amount(report, "$.summary.savings.amount", net);
		}
		if (net < 0) {
			amount(savings, "$.debt.amount", -net);
			amount(report, "$.summary.debt.amount", -net);
		}
	}

	private void budget(Account user, String budget, int spent, int count) throws Exception {
		ResultActions details = get(user, "/api/budgets/" + budget);
		amount(details, "$.spent", spent);
		amount(details, "$.net", 280000 - spent);
		get(user, "/api/budgets/" + budget + "/expenses").andExpect(jsonPath("$.data", hasSize(count)));
		amount(get(user, "/api/reports"), "$.budgets[0].spent.amount", spent);
	}

	private static void amount(ResultActions result, String path, int expected) throws Exception {
		result.andExpect(status().isOk()).andExpect(jsonPath(path).value((double) expected));
	}

}
