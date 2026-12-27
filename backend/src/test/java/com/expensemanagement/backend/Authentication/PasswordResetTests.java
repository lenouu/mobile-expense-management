package com.expensemanagement.backend.Authentication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.expensemanagement.backend.Regression.ApiTestSupport;

/** US06: the emailed link sets a new password, once, for a limited time. */
class PasswordResetTests extends ApiTestSupport {

	private static final String NEW_PASSWORD = "Different456!";

	@MockitoBean
	private JavaMailSender mailSender;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void theEmailedLinkSetsANewPasswordAndWorksOnce() throws Exception {
		Account account = newAccount();
		forgot(account.email());
		String token = emailedToken(account);

		reset(token, NEW_PASSWORD).andExpect(status().isOk());

		login(account.userName(), PASSWORD).andExpect(status().isUnauthorized());
		login(account.userName(), NEW_PASSWORD).andExpect(status().isOk());
		reset(token, "Another789!").andExpect(status().isBadRequest());
	}

	@Test
	void askingAgainCancelsTheFirstLink() throws Exception {
		Account account = newAccount();
		forgot(account.userName().toUpperCase(Locale.ROOT));
		String first = emailedToken(account);
		forgot(account.userName());
		String second = emailedToken(account);

		assertThat(second).isNotEqualTo(first);
		reset(first, NEW_PASSWORD).andExpect(status().isBadRequest());
		reset(second, NEW_PASSWORD).andExpect(status().isOk());
	}

	@Test
	void anExpiredLinkIsRefused() throws Exception {
		Account account = newAccount();
		forgot(account.email());
		String token = emailedToken(account);
		jdbc.update("update password_reset_tokens set expires_at = ? where user_id = ?",
				java.sql.Timestamp.from(Instant.now().minusSeconds(60)), account.id());

		reset(token, NEW_PASSWORD).andExpect(status().isBadRequest());
		login(account.userName(), PASSWORD).andExpect(status().isOk());
	}

	@Test
	void anUnknownAccountGetsTheSameAnswerAndNoEmail() throws Exception {
		forgot("nobody.at.all@example.com");
		verify(mailSender, never()).send(any(SimpleMailMessage.class));
	}

	@Test
	void theNewPasswordFollowsTheSameRules() throws Exception {
		Account account = newAccount();
		forgot(account.email());
		String token = emailedToken(account);
		reset(token, "short").andExpect(status().isBadRequest());
		reset(token, "a".repeat(80)).andExpect(status().isBadRequest());
		// A refused attempt does not use the link up.
		reset(token, NEW_PASSWORD).andExpect(status().isOk());
	}

	private void forgot(String identifier) throws Exception {
		post(null, "/api/auth/password/forgot", "{\"identifier\":\"" + identifier + "\"}")
			.andExpect(status().isAccepted())
			.andExpect(content().string(""));
	}

	private ResultActions reset(String token, String password)
			throws Exception {
		return post(null, "/api/auth/password/reset",
				"{\"token\":\"" + token + "\",\"newPassword\":\"" + password + "\"}");
	}

	/** The token in the last email, which must have gone to the account's own address. */
	private String emailedToken(Account account) {
		ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
		verify(mailSender, atLeastOnce()).send(mail.capture());
		assertThat(mail.getValue().getTo()).containsExactly(account.email());
		return mail.getValue().getText().replaceAll("(?s).*token=(\\S+).*", "$1");
	}

}
