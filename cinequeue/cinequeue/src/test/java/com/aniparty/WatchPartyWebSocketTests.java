package com.aniparty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WatchPartyWebSocketTests {

	@LocalServerPort
	private int port;

	@Autowired
	private WatchPartyService watchPartyService;

	@Test
	void hostAndGuestPagesRenderTheirPartyIdentity() throws Exception {
		WatchPartyService.HostRoom room = watchPartyService.createRoom();
		HttpClient client = HttpClient.newHttpClient();
		try {
			String baseUrl = "http://localhost:" + port;
			HttpResponse<String> hostResponse = client.send(
					HttpRequest.newBuilder(URI.create(baseUrl + "/")).GET().build(),
					HttpResponse.BodyHandlers.ofString());
			HttpResponse<String> guestResponse = client.send(
					HttpRequest.newBuilder(URI.create(baseUrl + "/?party=" + room.code())).GET().build(),
					HttpResponse.BodyHandlers.ofString());

			assertEquals(200, hostResponse.statusCode());
			assertTrue(hostResponse.body().contains("data-host=\"true\""));
			assertTrue(hostResponse.body().contains("data-invite-origin="));
			assertEquals(200, guestResponse.statusCode());
			assertTrue(guestResponse.body().contains("data-party-code=\"" + room.code() + "\""));
			assertTrue(guestResponse.body().contains("data-host=\"false\""));
			assertFalse(guestResponse.body().contains(room.hostToken()));
		} finally {
			client.close();
		}
	}

	@Test
	void hostAndGuestShareQueueAndPlaybackState() throws Exception {
		WatchPartyService.HostRoom room = watchPartyService.createRoom();
		MessageListener hostMessages = new MessageListener();
		MessageListener guestMessages = new MessageListener();
		HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
		URI endpoint = URI.create("ws://localhost:" + port + "/ws/watch-party");

		WebSocket host = client.newWebSocketBuilder()
				.buildAsync(endpoint, hostMessages).get(5, TimeUnit.SECONDS);
		WebSocket guest = null;
		try {
			host.sendText("{\"action\":\"join\",\"code\":\"" + room.code()
					+ "\",\"hostToken\":\"" + room.hostToken() + "\"}", true).join();
			assertTrue(hostMessages.awaitContaining("\"participantCount\":1").contains("\"host\":true"));

			guest = client.newWebSocketBuilder().buildAsync(endpoint, guestMessages).get(5, TimeUnit.SECONDS);
			guest.sendText("{\"action\":\"join\",\"code\":\"" + room.code() + "\"}", true).join();
			assertTrue(hostMessages.awaitContaining("\"participantCount\":2").contains("\"host\":true"));
			assertTrue(guestMessages.awaitContaining("\"participantCount\":2").contains("\"host\":false"));

			guest.sendText("{\"action\":\"add\",\"video\":{\"url\":\"https://example.com/party.mp4\","
					+ "\"type\":\"video\",\"title\":\"Shared video\"}}", true).join();
			assertTrue(hostMessages.awaitContaining("\"title\":\"Shared video\"").contains("\"currentIndex\":0"));
			assertTrue(guestMessages.awaitContaining("\"title\":\"Shared video\"").contains("\"currentIndex\":0"));

			guest.sendText("{\"action\":\"clear\"}", true).join();
			assertTrue(guestMessages.awaitContaining("\"type\":\"error\"").contains("Only the host"));

			host.sendText("{\"action\":\"playback\",\"playing\":false,\"currentTime\":12,\"muted\":true}", true).join();
			assertTrue(guestMessages.awaitContaining("\"currentTime\":12.0").contains("\"playing\":false"));
		} finally {
			close(guest);
			close(host);
			client.close();
		}
	}

	private void close(WebSocket socket) {
		if (socket != null && !socket.isOutputClosed()) {
			socket.sendClose(WebSocket.NORMAL_CLOSURE, "test complete").join();
		}
	}

	private static final class MessageListener implements WebSocket.Listener {
		private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();

		@Override
		public void onOpen(WebSocket webSocket) {
			webSocket.request(1);
		}

		@Override
		public CompletableFuture<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			messages.add(data.toString());
			webSocket.request(1);
			return CompletableFuture.completedFuture(null);
		}

		private String awaitContaining(String expected) throws InterruptedException {
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
			while (System.nanoTime() < deadline) {
				String message = messages.poll(100, TimeUnit.MILLISECONDS);
				if (message != null && message.contains(expected)) {
					return message;
				}
			}
			throw new AssertionError("Timed out waiting for WebSocket message containing: " + expected);
		}
	}
}
