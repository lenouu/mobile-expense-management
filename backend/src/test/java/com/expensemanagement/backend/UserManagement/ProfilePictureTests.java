package com.expensemanagement.backend.UserManagement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import com.expensemanagement.backend.Regression.ApiTestSupport;

/** Uploading, replacing, reading and removing a profile picture. */
class ProfilePictureTests extends ApiTestSupport {

	private static final String PHOTO = "/api/users/me/photo";

	@Test
	void anUploadIsShrunkServedAndReplacedByTheNextOne() throws Exception {
		Account account = newAccount();
		String first = read(upload(account, png(1024, 512)).andExpect(status().isOk()), "$.profilePictureReference");

		byte[] served = get(null, "/api/avatars/" + first).andExpect(status().isOk())
			.andExpect(content().contentType("image/jpeg"))
			.andReturn()
			.getResponse()
			.getContentAsByteArray();
		BufferedImage image = ImageIO.read(new ByteArrayInputStream(served));
		assertThat(image.getWidth()).isEqualTo(512);
		assertThat(image.getHeight()).isEqualTo(256);

		String second = read(upload(account, png(10, 10)).andExpect(status().isOk()), "$.profilePictureReference");
		get(null, "/api/avatars/" + first).andExpect(status().isNotFound());
		get(null, "/api/avatars/" + second).andExpect(status().isOk());

		delete(account, PHOTO, null).andExpect(status().isNoContent());
		get(null, "/api/avatars/" + second).andExpect(status().isNotFound());
		get(account, "/api/users/me").andExpect(jsonPath("$.profilePictureReference").isEmpty());
	}

	@Test
	void aFileThatIsNotAnImageIsRefused() throws Exception {
		Account account = newAccount();
		upload(account, "just text".getBytes()).andExpect(status().isBadRequest());
		post(account, PHOTO, "{\"image\":\"***\"}").andExpect(status().isBadRequest());
		post(account, PHOTO, "{\"image\":\"\"}").andExpect(status().isBadRequest());
	}

	@Test
	void onlyStoredPicturesCanBeRead() throws Exception {
		get(null, "/api/avatars/application.properties").andExpect(status().isNotFound());
		get(null, "/api/avatars/" + UNKNOWN_ID + ".jpg").andExpect(status().isNotFound());
	}

	private ResultActions upload(Account account, byte[] image)
			throws Exception {
		return post(account, PHOTO, "{\"image\":\"" + Base64.getEncoder().encodeToString(image) + "\"}");
	}

	private static byte[] png(int width, int height) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", output);
		return output.toByteArray();
	}

}
