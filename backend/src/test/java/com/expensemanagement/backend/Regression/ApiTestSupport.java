package com.expensemanagement.backend.Regression;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.expensemanagement.backend.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;

/**
 * What every API regression test needs: the running application, a fresh account, and short calls.
 * Each test registers its own users, so records never leak between tests.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = { "app.seed.enabled=true", "app.uploads.dir=target/test-uploads" })
@AutoConfigureMockMvc
public abstract class ApiTestSupport {

	protected static final String PASSWORD = "Password123!";

	protected static final String UNKNOWN_ID = "00000000-0000-0000-0000-000000000000";

	@Autowired
	protected MockMvc mockMvc;

	public record Account(UUID id, String userName, String token) {
		public String email() {
			return userName + "@example.com";
		}
	}

	/** Calls the API as {@code account}, or without a token when it is null. */
	protected ResultActions call(Account account, HttpMethod method, String path, String json) throws Exception {
		var call = request(method, path);
		if (account != null) {
			call.header(HttpHeaders.AUTHORIZATION, account.token());
		}
		if (json != null) {
			call.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mockMvc.perform(call);
	}

	protected ResultActions get(Account account, String path) throws Exception {
		return call(account, HttpMethod.GET, path, null);
	}

	protected ResultActions post(Account account, String path, String json) throws Exception {
		return call(account, HttpMethod.POST, path, json);
	}

	protected ResultActions put(Account account, String path, String json) throws Exception {
		return call(account, HttpMethod.PUT, path, json);
	}

	protected ResultActions patch(Account account, String path, String json) throws Exception {
		return call(account, HttpMethod.PATCH, path, json);
	}

	protected ResultActions delete(Account account, String path, String json) throws Exception {
		return call(account, HttpMethod.DELETE, path, json);
	}

	/** Creates a record and returns its id. */
	protected String create(Account account, String path, String json) throws Exception {
		return read(post(account, path, json).andExpect(status().isCreated()), "$.id");
	}

	protected static <T> T read(ResultActions result, String jsonPath) throws Exception {
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(), jsonPath);
	}

	protected static String uniqueName() {
		return "user." + UUID.randomUUID().toString().substring(0, 8);
	}

	protected ResultActions register(String userName, String email, String password) throws Exception {
		return post(null, "/api/auth/register", "{\"userName\":\"" + userName + "\",\"email\":\"" + email
				+ "\",\"password\":\"" + password + "\",\"firstName\":\"Test\",\"lastName\":\"User\"}");
	}

	protected ResultActions login(String usernameOrEmail, String password) throws Exception {
		return post(null, "/api/auth/login",
				"{\"usernameOrEmail\":\"" + usernameOrEmail + "\",\"password\":\"" + password + "\"}");
	}

	protected Account signIn(String userName) throws Exception {
		ResultActions login = login(userName, PASSWORD).andExpect(status().isOk());
		return new Account(UUID.fromString(read(login, "$.user.id")), userName,
				"Bearer " + read(login, "$.accessToken"));
	}

	protected Account newAccount() throws Exception {
		String userName = uniqueName();
		register(userName, userName + "@example.com", PASSWORD).andExpect(status().isCreated());
		return signIn(userName);
	}

	/** One of the two administrators the development seed creates. */
	protected Account admin() throws Exception {
		return signIn("admin.amina");
	}

	protected String categoryId(Account account, String name) throws Exception {
		List<String> ids = read(get(account, "/api/categories?size=100"),
				"$.data[?(@.name == '" + name + "')].id");
		return ids.get(0);
	}

	protected static String expense(String amount, Object date, String categoryId, String budgetId) {
		return "{\"amount\":{\"amount\":" + amount + "},\"date\":\"" + date + "\",\"categoryId\":\"" + categoryId
				+ "\"" + (budgetId == null ? "" : ",\"budgetId\":\"" + budgetId + "\"") + "}";
	}

	protected static String income(String amount, Object date, String source) {
		return "{\"amount\":{\"amount\":" + amount + "},\"date\":\"" + date + "\",\"source\":\"" + source + "\"}";
	}

}
