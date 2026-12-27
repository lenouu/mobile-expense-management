package com.expensemanagement.backend.NotificationManagement;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.expensemanagement.backend.NotificationManagement.Entities.NotificationKind;
import com.expensemanagement.backend.NotificationManagement.Services.ServiceInterface.NotificationService;
import com.expensemanagement.backend.Regression.ApiTestSupport;

/** The inbox: newest first, read one by one or all at once, and private. */
class NotificationTests extends ApiTestSupport {

	private static final String INBOX = "/api/notifications";

	@Autowired
	private NotificationService notificationService;

	@Test
	void messagesAreNewestFirstAndCanBeRead() throws Exception {
		Account account = newAccount();
		get(account, INBOX).andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.unread").value(0));
		for (String title : new String[] { "First", "Second", "Third" }) {
			notificationService.notify(account.id(), NotificationKind.BUDGET_PERIOD_CLOSED, title, "Body");
		}

		var inbox = get(account, INBOX).andExpect(jsonPath("$.unread").value(3))
			.andExpect(jsonPath("$.items[*].title", contains("Third", "Second", "First")));
		String third = read(inbox, "$.items[0].id");

		// Reading it twice counts once.
		for (int i = 0; i < 2; i++) {
			patch(account, INBOX + "/" + third + "/read", null).andExpect(status().isOk())
				.andExpect(jsonPath("$.unread").value(2))
				.andExpect(jsonPath("$.items[0].read").value(true));
		}
		patch(account, INBOX + "/read-all", null).andExpect(status().isOk())
			.andExpect(jsonPath("$[*].read", everyItem(is(true))));
		get(account, INBOX).andExpect(jsonPath("$.unread").value(0));
	}

	@Test
	void anotherUsersMessageIsNeitherListedNorMarked() throws Exception {
		Account owner = newAccount();
		Account other = newAccount();
		notificationService.notify(owner.id(), NotificationKind.EDIT_WINDOW_CLOSING, "Private", "Body");
		String id = read(get(owner, INBOX), "$.items[0].id");

		get(other, INBOX).andExpect(jsonPath("$.items", hasSize(0)));
		patch(other, INBOX + "/" + id + "/read", null).andExpect(status().isNotFound());
		patch(other, INBOX + "/read-all", null).andExpect(status().isOk());
		get(owner, INBOX).andExpect(jsonPath("$.unread").value(1));
	}

}
