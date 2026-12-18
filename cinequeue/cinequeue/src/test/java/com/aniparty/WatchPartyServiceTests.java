package com.aniparty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WatchPartyServiceTests {

	private final WatchPartyService service = new WatchPartyService();

	@Test
	void guestCanAddVideoAndAllParticipantsSeeSharedQueue() {
		WatchPartyService.HostRoom room = service.createRoom();
		WatchPartyService.JoinResult join = service.join(room.code(), "");

		assertFalse(join.host());
		service.update(room.code(), join.host(), message("add", new VideoItem(
				"https://youtu.be/abcdefghijk", "youtube", "abcdefghijk", "Shared video"), null));

		PartySnapshot snapshot = service.snapshot(room.code());
		assertEquals(1, snapshot.queue().size());
		assertEquals("Shared video", snapshot.queue().get(0).title());
		assertEquals(0, snapshot.currentIndex());
		assertTrue(snapshot.playing());
		assertEquals(1, snapshot.participantCount());
	}

	@Test
	void guestCannotChangePlaybackOrRemoveQueueItems() {
		WatchPartyService.HostRoom room = service.createRoom();
		service.update(room.code(), false, message("add", new VideoItem(
				"https://youtu.be/abcdefghijk", "youtube", "abcdefghijk", "Shared video"), null));

		assertThrows(SecurityException.class,
				() -> service.update(room.code(), false, message("remove", null, 0)));
		assertThrows(SecurityException.class,
				() -> service.update(room.code(), false, message("playback", null, null)));
	}

	@Test
	void removingEarlierVideoKeepsSelectedVideoInSync() {
		WatchPartyService.HostRoom room = service.createRoom();
		service.update(room.code(), true, message("add", new VideoItem(
				"https://example.com/first.mp4", "video", null, "First"), null));
		service.update(room.code(), true, message("add", new VideoItem(
				"https://example.com/second.mp4", "video", null, "Second"), null));
		service.update(room.code(), true, message("select", null, 1));
		service.update(room.code(), true, message("remove", null, 0));

		PartySnapshot snapshot = service.snapshot(room.code());
		assertEquals(0, snapshot.currentIndex());
		assertEquals("Second", snapshot.queue().get(snapshot.currentIndex()).title());
	}

	private PartyMessage message(String action, VideoItem video, Integer index) {
		return new PartyMessage(action, null, null, video, index, null, null, null);
	}
}
