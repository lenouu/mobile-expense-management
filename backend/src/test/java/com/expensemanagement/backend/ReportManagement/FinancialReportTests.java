package com.expensemanagement.backend.ReportManagement;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.expensemanagement.backend.PeriodManagement.Entities.FinancialPeriod;
import com.expensemanagement.backend.PeriodManagement.Entities.FinancialPeriodSettings;
import com.expensemanagement.backend.PeriodManagement.Repositories.FinancialPeriodSettingsRepository;
import com.expensemanagement.backend.PeriodManagement.Services.ServiceInterface.FinancialPeriodService;
import com.expensemanagement.backend.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;

/**
 * US55 end to end: {@code GET /api/reports}. Every test registers its own users, so records never
 * leak between tests.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "app.seed.enabled=true")
@AutoConfigureMockMvc
class FinancialReportTests {

	private static final String PASSWORD = "Password123!";

	private static final LocalDate TODAY = LocalDate.now();

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private FinancialPeriodService periodService;

	@Autowired
	private FinancialPeriodSettingsRepository settingsRepository;

	@Test
	void theReportShowsTheTotalsTheBreakdownsAndEveryTransaction() throws Exception {
		User user = registerAndLogin();
		startedMonthsAgo(user, 1);
		String food = categoryId(user, "Food & Groceries");
		income(user, "350000", TODAY, "Salary");
		expense(user, "3000", TODAY, food, "Lunch", null);
		expense(user, "6000", TODAY, food, "Market", null);
		expense(user, "1000", TODAY, categoryId(user, "Transport"), "Taxi", null);

		report(user, null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.period.status").value("CURRENT"))
			.andExpect(jsonPath("$.currency").value("XAF"))
			.andExpect(jsonPath("$.summary.totalIncome.amount").value(350000))
			.andExpect(jsonPath("$.summary.totalExpenses.amount").value(10000))
			.andExpect(jsonPath("$.summary.savings.amount").value(340000))
			.andExpect(jsonPath("$.summary.debt").value(nullValue()))
			.andExpect(jsonPath("$.summary.incomeCount").value(1))
			.andExpect(jsonPath("$.summary.expenseCount").value(3))
			// Largest first, with each one's part of the spending.
			.andExpect(jsonPath("$.spendingByCategory[*].name", contains("Food & Groceries", "Transport")))
			.andExpect(jsonPath("$.spendingByCategory[*].share", contains(90.0, 10.0)))
			.andExpect(jsonPath("$.spendingByCategory[0].total.amount").value(9000))
			.andExpect(jsonPath("$.spendingByCategory[0].count").value(2))
			.andExpect(jsonPath("$.incomeBySource[0].name").value("Salary"))
			.andExpect(jsonPath("$.incomeBySource[0].share").value(100.0))
			.andExpect(jsonPath("$.transactions[*].type", contains("INCOME", "EXPENSE", "EXPENSE", "EXPENSE")))
			.andExpect(jsonPath("$.transactions[1].description").value("Lunch"))
			.andExpect(jsonPath("$.transactions[1].label").value("Food & Groceries"));
	}

	@Test
	void aPastPeriodHoldsOnlyItsOwnTransactionsAndItsDebtIsCarriedForward() throws Exception {
		User user = registerAndLogin();
		startedMonthsAgo(user, 1);
		FinancialPeriod current = periodService.current(user.id());
		FinancialPeriod past = periodService.previous(current).orElseThrow();
		String other = categoryId(user, "Other");
		// Last day of the past period, first day of this one: the boundary must not leak either way.
		income(user, "10000", past.getStartDate(), "Salary");
		expense(user, "25000", past.getEndDate(), other, "Before", null);
		income(user, "50000", current.getStartDate(), "Salary");

		report(user, past.getId())
			.andExpect(jsonPath("$.period.status").value("PAST"))
			.andExpect(jsonPath("$.transactions", hasSize(2)))
			.andExpect(jsonPath("$.summary.savings").value(nullValue()))
			.andExpect(jsonPath("$.summary.debt.amount").value(15000));

		report(user, current.getId())
			.andExpect(jsonPath("$.transactions", hasSize(1)))
			.andExpect(jsonPath("$.summary.carriedDebt.amount").value(15000))
			.andExpect(jsonPath("$.summary.savings.amount").value(35000));
	}

	@Test
	void theBudgetIsComparedWithWhatWasSpentUnderIt() throws Exception {
		User user = registerAndLogin();
		String transport = categoryId(user, "Transport");
		String budget = budget(user, transport);
		expense(user, "53000", TODAY, transport, "Taxis", budget);
		// Not counted against the budget, so it is in the totals but not in the budget.
		expense(user, "2000", TODAY, transport, "Other taxi", null);

		report(user, null)
			.andExpect(jsonPath("$.summary.totalExpenses.amount").value(55000))
			.andExpect(jsonPath("$.budgets", hasSize(1)))
			.andExpect(jsonPath("$.budgets[0].name").value("My plan"))
			.andExpect(jsonPath("$.budgets[0].planned.amount").value(280000))
			.andExpect(jsonPath("$.budgets[0].spent.amount").value(53000))
			.andExpect(jsonPath("$.budgets[0].balance.amount").value(227000))
			.andExpect(jsonPath("$.budgets[0].categories[0].name").value("Transport"))
			.andExpect(jsonPath("$.budgets[0].categories[0].balance.amount").value(-3000));
	}

	@Test
	void aPeriodWithNothingRecordedIsAReportOfZeros() throws Exception {
		report(registerAndLogin(), null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalIncome.amount").value(0))
			.andExpect(jsonPath("$.summary.totalExpenses.amount").value(0))
			.andExpect(jsonPath("$.summary.savings").value(nullValue()))
			.andExpect(jsonPath("$.summary.debt").value(nullValue()))
			.andExpect(jsonPath("$.spendingByCategory", hasSize(0)))
			.andExpect(jsonPath("$.budgets", hasSize(0)))
			.andExpect(jsonPath("$.transactions", hasSize(0)));
	}

	@Test
	void anotherUsersMoneyAndPeriodsAreNeverReported() throws Exception {
		User user = registerAndLogin();
		User other = registerAndLogin();
		String transport = categoryId(other, "Transport");
		income(other, "500000", TODAY, "Salary");
		expense(other, "9000", TODAY, transport, "Theirs", budget(other, transport));

		report(user, null)
			.andExpect(jsonPath("$.transactions", hasSize(0)))
			.andExpect(jsonPath("$.budgets", hasSize(0)));
		report(user, periodService.current(other.id()).getId())
			.andExpect(status().isNotFound());
	}

	@Test
	void anInvalidPeriodIdIsRefusedAndATokenIsRequired() throws Exception {
		mockMvc.perform(get("/api/reports").param("periodId", "abc")
				.header(HttpHeaders.AUTHORIZATION, registerAndLogin().token()))
			.andExpect(status().isBadRequest());
		mockMvc.perform(get("/api/reports")).andExpect(status().isUnauthorized());
	}

	/** As if the account had been created that many months ago, so it has past periods. */
	private void startedMonthsAgo(User user, int months) {
		FinancialPeriodSettings settings = periodService.settings(user.id());
		settings.setAnchorDate(TODAY.minusMonths(months));
		settingsRepository.save(settings);
	}

	private ResultActions report(User user, UUID periodId) throws Exception {
		var request = get("/api/reports").header(HttpHeaders.AUTHORIZATION, user.token());
		return mockMvc.perform(periodId == null ? request : request.param("periodId", periodId.toString()));
	}

	private void income(User user, String amount, LocalDate date, String source) throws Exception {
		send(user, "/api/incomes", "{\"amount\":{\"amount\":" + amount + "},\"date\":\"" + date + "\",\"source\":\""
				+ source + "\"}");
	}

	private void expense(User user, String amount, LocalDate date, String categoryId, String description,
			String budgetId) throws Exception {
		send(user, "/api/expenses",
				"{\"amount\":{\"amount\":" + amount + "},\"date\":\"" + date + "\",\"categoryId\":\"" + categoryId
						+ "\",\"description\":\"" + description + "\""
						+ (budgetId == null ? "" : ",\"budgetId\":\"" + budgetId + "\"") + "}");
	}

	/** 280 000 over 30 days from today, 50 000 of it for one category. */
	private String budget(User user, String categoryId) throws Exception {
		return JsonPath.read(send(user, "/api/budgets",
				"{\"name\":\"My plan\",\"startDate\":\"" + TODAY + "\",\"endDate\":\"" + TODAY.plusDays(29)
						+ "\",\"overallAmount\":280000,\"allocations\":[{\"categoryId\":\"" + categoryId
						+ "\",\"allocatedAmount\":50000}]}"),
				"$.id");
	}

	private String send(User user, String path, String json) throws Exception {
		return mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, user.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content(json))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
	}

	private String categoryId(User user, String name) throws Exception {
		String body = mockMvc.perform(get("/api/categories").param("size", "100")
				.header(HttpHeaders.AUTHORIZATION, user.token()))
			.andReturn()
			.getResponse()
			.getContentAsString();
		List<String> ids = JsonPath.read(body, "$.data[?(@.name == '" + name + "')].id");
		return ids.get(0);
	}

	private record User(UUID id, String token) {
	}

	private User registerAndLogin() throws Exception {
		String userName = "user." + UUID.randomUUID().toString().substring(0, 8);
		mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
				.content("{\"userName\":\"" + userName + "\",\"email\":\"" + userName + "@example.com\","
						+ "\"password\":\"" + PASSWORD + "\",\"firstName\":\"Test\",\"lastName\":\"User\"}"))
			.andExpect(status().isCreated());
		String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"usernameOrEmail\":\"" + userName + "\",\"password\":\"" + PASSWORD + "\"}"))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return new User(UUID.fromString(JsonPath.read(body, "$.user.id")),
				"Bearer " + JsonPath.read(body, "$.accessToken"));
	}

}
