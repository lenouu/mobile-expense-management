package com.expensemanagement.backend.CaptureManagement;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

import com.expensemanagement.backend.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;

/**
 * US37 end to end: reviewing a captured transaction. The basic confirm and dismiss are in
 * {@link SmsCaptureTests}; these cover what US37 adds - the expense's origin, confirming into a
 * budget in the account's currency, and bringing a dismissed capture back.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "app.seed.enabled=true")
@AutoConfigureMockMvc
class CaptureReviewTests {

	private static final String PASSWORD = "Password123!";

	private static final String TODAY = LocalDate.now().toString();

	private static final String MTN = "Y'ello! Vous avez payé 5 000 FCFA à ENEO le 12/05/2026 à 10:22:33. "
			+ "Frais: 100 FCFA. ID de transaction: 8945123301.";

	private static final String ORANGE = "Orange Money: Transfert de 20000 FCFA vers le 237699887766 ESSOMBA Hélène "
			+ "réussi. Frais: 200 FCFA. ID Transaction: CI260511.1530.B98765.";

	@Autowired
	private MockMvc mockMvc;

	@Test
	void aConfirmedExpenseRemembersWhichSmsItCameFromEvenAfterAnEdit() throws Exception {
		String token = registerAndLogin();
		String category = categoryId(token, "Other");
		String expenseId = confirm(token, capture(token, MTN), expenseJson("5100", category, null));

		mockMvc.perform(get("/api/expenses/" + expenseId).header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.origin").value("MTN_MOMO_SMS"));

		// The user edits it like any other expense; it still came from the SMS.
		mockMvc.perform(put("/api/expenses/" + expenseId).header(HttpHeaders.AUTHORIZATION, token)
				.contentType(MediaType.APPLICATION_JSON)
				.content(expenseJson("5000", category, null)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.amount.amount").value(5000))
			.andExpect(jsonPath("$.origin").value("MTN_MOMO_SMS"));

		String orange = confirm(token, capture(token, ORANGE), expenseJson("20200", category, null));
		mockMvc.perform(get("/api/expenses/" + orange).header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.origin").value("ORANGE_MONEY_SMS"));
	}

	@Test
	void anExpenseTypedByHandHasNoOrigin() throws Exception {
		String token = registerAndLogin();
		mockMvc.perform(post("/api/expenses").header(HttpHeaders.AUTHORIZATION, token)
				.contentType(MediaType.APPLICATION_JSON)
				.content(expenseJson("2500", categoryId(token, "Transport"), null)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.origin").value(nullValue()));
	}

	@Test
	void aCaptureCanBeConfirmedIntoABudgetInTheAccountsCurrency() throws Exception {
		String token = registerAndLogin();
		String budget = createBudget(token);
		String capture = capture(token, MTN);

		// No currency in the body: the account's own is used, as for any expense.
		String expenseId = confirm(token, capture, expenseJson("5100", categoryId(token, "Other"), budget));

		mockMvc.perform(get("/api/expenses/" + expenseId).header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.amount.currency").value("XAF"))
			.andExpect(jsonPath("$.budget.id").value(budget));
		mockMvc.perform(get("/api/budgets/" + budget).header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.spent").value(5100.00));
	}

	@Test
	void anotherCurrencyThanTheAccountsIsRefusedAndNothingIsSaved() throws Exception {
		String token = registerAndLogin();
		String capture = capture(token, MTN);

		mockMvc.perform(post("/api/captures/" + capture + "/confirm").header(HttpHeaders.AUTHORIZATION, token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"amount\":{\"amount\":5100,\"currency\":\"EUR\"},\"date\":\"" + TODAY
						+ "\",\"categoryId\":\"" + categoryId(token, "Other") + "\"}"))
			.andExpect(status().isBadRequest());

		mockMvc.perform(get("/api/captures/" + capture).header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.status").value("PENDING"));
		mockMvc.perform(get("/api/expenses").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.totalElements").value(0));
	}

	@Test
	void aDismissedCaptureCanBeBroughtBackAndThenConfirmed() throws Exception {
		String token = registerAndLogin();
		String capture = capture(token, MTN);
		mockMvc.perform(post("/api/captures/" + capture + "/dismiss").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.status").value("DISMISSED"));

		mockMvc.perform(post("/api/captures/" + capture + "/restore").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.reviewedAt").value(nullValue()));
		mockMvc.perform(get("/api/captures?status=PENDING").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.data", hasSize(1)));

		confirm(token, capture, expenseJson("5100", categoryId(token, "Other"), null));
		mockMvc.perform(get("/api/expenses").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.totalElements").value(1));
	}

	@Test
	void onlyADismissedCaptureCanBeRestored() throws Exception {
		String token = registerAndLogin();
		String pending = capture(token, ORANGE);
		mockMvc.perform(post("/api/captures/" + pending + "/restore").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(status().isUnprocessableEntity());

		String confirmed = capture(token, MTN);
		confirm(token, confirmed, expenseJson("5100", categoryId(token, "Other"), null));
		mockMvc.perform(post("/api/captures/" + confirmed + "/restore").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.code").value("business_rule_violation"));

		// Still one expense: a confirmed SMS can never become a second one.
		mockMvc.perform(get("/api/expenses").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.totalElements").value(1));
	}

	@Test
	void reviewedCapturesAreListedByStatus() throws Exception {
		String token = registerAndLogin();
		confirm(token, capture(token, MTN), expenseJson("5100", categoryId(token, "Other"), null));
		String dismissed = capture(token, ORANGE);
		mockMvc.perform(post("/api/captures/" + dismissed + "/dismiss").header(HttpHeaders.AUTHORIZATION, token));

		mockMvc.perform(get("/api/captures?status=CONFIRMED").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.data", hasSize(1)))
			.andExpect(jsonPath("$.data[0].expenseId").exists());
		mockMvc.perform(get("/api/captures?status=DISMISSED").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.data", hasSize(1)))
			.andExpect(jsonPath("$.data[0].id").value(dismissed));
	}

	@Test
	void anotherUserCannotRestoreMyCapture() throws Exception {
		String token = registerAndLogin();
		String capture = capture(token, MTN);
		mockMvc.perform(post("/api/captures/" + capture + "/dismiss").header(HttpHeaders.AUTHORIZATION, token));

		mockMvc.perform(post("/api/captures/" + capture + "/restore").header(HttpHeaders.AUTHORIZATION, registerAndLogin()))
			.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/captures/" + capture).header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(jsonPath("$.status").value("DISMISSED"));
	}

	private String capture(String token, String text) throws Exception {
		String body = mockMvc.perform(post("/api/captures/sms").header(HttpHeaders.AUTHORIZATION, token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"text\":\"" + text.replace("\"", "\\\"") + "\"}"))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private String confirm(String token, String captureId, String expenseJson) throws Exception {
		ResultActions result = mockMvc.perform(post("/api/captures/" + captureId + "/confirm")
			.header(HttpHeaders.AUTHORIZATION, token)
			.contentType(MediaType.APPLICATION_JSON)
			.content(expenseJson))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CONFIRMED"));
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.expenseId");
	}

	private static String expenseJson(String amount, String categoryId, String budgetId) {
		return "{\"amount\":{\"amount\":" + amount + "},\"date\":\"" + TODAY + "\",\"categoryId\":\"" + categoryId + "\""
				+ (budgetId == null ? "" : ",\"budgetId\":\"" + budgetId + "\"") + "}";
	}

	/** A 30-day budget from today: its edit window lasts about 1.8 days, whatever the time of day. */
	private String createBudget(String token) throws Exception {
		String body = mockMvc.perform(post("/api/budgets").header(HttpHeaders.AUTHORIZATION, token)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"December plan\",\"startDate\":\"" + TODAY + "\",\"endDate\":\""
						+ LocalDate.now().plusDays(29) + "\",\"overallAmount\":100000}"))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private String categoryId(String token, String name) throws Exception {
		String body = mockMvc.perform(get("/api/categories").param("size", "100")
				.header(HttpHeaders.AUTHORIZATION, token))
			.andReturn().getResponse().getContentAsString();
		List<String> ids = JsonPath.read(body, "$.data[?(@.name == '" + name + "')].id");
		return ids.get(0);
	}

	private String registerAndLogin() throws Exception {
		String userName = "user." + UUID.randomUUID().toString().substring(0, 8);
		mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
				.content("{\"userName\":\"" + userName + "\",\"email\":\"" + userName + "@example.com\","
						+ "\"password\":\"" + PASSWORD + "\",\"firstName\":\"Test\",\"lastName\":\"User\"}"))
			.andExpect(status().isCreated());
		String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"usernameOrEmail\":\"" + userName + "\",\"password\":\"" + PASSWORD + "\"}"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		return "Bearer " + JsonPath.read(body, "$.accessToken");
	}

}
