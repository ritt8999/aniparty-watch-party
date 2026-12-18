package com.aniparty;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class WatchPartyService {

	private static final String CODE_CHARACTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
	private static final int MAX_QUEUE_SIZE = 100;
	private static final Duration ROOM_IDLE_TIMEOUT = Duration.ofMinutes(30);

	private final SecureRandom random = new SecureRandom();
	private final ConcurrentMap<String, Room> rooms = new ConcurrentHashMap<>();

	public HostRoom getOrCreateHostRoom(String code, String hostToken) {
		if (isHostRoom(code, hostToken)) {
			return new HostRoom(code, hostToken);
		}
		return createRoom();
	}

	public HostRoom createRoom() {
		while (true) {
			String code = generateCode();
			String hostToken = UUID.randomUUID().toString();
			if (rooms.putIfAbsent(code, new Room(hostToken)) == null) {
				return new HostRoom(code, hostToken);
			}
		}
	}

	public boolean isHostRoom(String code, String hostToken) {
		if (code == null || hostToken == null) {
			return false;
		}
		Room room = rooms.get(code.toUpperCase(Locale.ROOT));
		return room != null && matchesToken(room.hostToken, hostToken);
	}

	public JoinResult join(String code, String hostToken) {
		if (code == null || !code.matches("[A-Z2-9]{6}")) {
			return null;
		}
		Room room = rooms.get(code);
		if (room == null) {
			return null;
		}
		synchronized (room) {
			room.participantCount++;
			room.lastActivity = Instant.now();
			return new JoinResult(matchesToken(room.hostToken, hostToken), snapshot(room));
		}
	}

	public PartySnapshot update(String code, boolean host, PartyMessage message) {
		if (message == null || message.action() == null) {
			throw new IllegalArgumentException("The party action is missing.");
		}
		Room room = rooms.get(code);
		if (room == null) {
			throw new IllegalArgumentException("This party no longer exists. Ask the host for a new invite.");
		}
		synchronized (room) {
			Instant now = Instant.now();
			if (room.playing) {
				room.currentTime += Duration.between(room.lastPlaybackUpdate, now).toMillis() / 1000.0;
			}
			room.lastPlaybackUpdate = now;
			switch (message.action()) {
				case "add" -> addVideo(room, message.video());
				case "remove" -> {
					requireHost(host);
					removeVideo(room, requireIndex(message.index()));
				}
				case "clear" -> {
					requireHost(host);
					room.queue.clear();
					room.currentIndex = -1;
					room.playing = false;
					room.currentTime = 0;
				}
				case "select" -> {
					requireHost(host);
					int index = requireIndex(message.index());
					if (index >= room.queue.size()) {
						throw new IllegalArgumentException("That video is no longer in the queue.");
					}
					room.currentIndex = index;
					room.currentTime = 0;
					room.playing = true;
				}
				case "playback" -> {
					requireHost(host);
					if (room.currentIndex < 0) {
						throw new IllegalArgumentException("Add a video before controlling playback.");
					}
					if (message.playing() != null) {
						room.playing = message.playing();
					}
					if (message.currentTime() != null && Double.isFinite(message.currentTime())) {
						room.currentTime = Math.max(0, message.currentTime());
					}
					if (message.muted() != null) {
						room.muted = message.muted();
					}
				}
				default -> throw new IllegalArgumentException("Unknown party action.");
			}
			room.lastActivity = now;
			return snapshot(room);
		}
	}

	public void disconnect(String code) {
		Room room = rooms.get(code);
		if (room == null) {
			return;
		}
		synchronized (room) {
			room.participantCount = Math.max(0, room.participantCount - 1);
			room.lastActivity = Instant.now();
		}
	}

	public PartySnapshot snapshot(String code) {
		Room room = rooms.get(code);
		if (room == null) {
			throw new IllegalArgumentException("This party no longer exists. Ask the host for a new invite.");
		}
		synchronized (room) {
			return snapshot(room);
		}
	}

	@Scheduled(fixedDelay = 60_000)
	public void removeIdleRooms() {
		Instant cutoff = Instant.now().minus(ROOM_IDLE_TIMEOUT);
		rooms.forEach((code, room) -> {
			synchronized (room) {
				if (room.participantCount == 0 && room.lastActivity.isBefore(cutoff)) {
					rooms.remove(code, room);
				}
			}
		});
	}

	private void addVideo(Room room, VideoItem video) {
		if (room.queue.size() >= MAX_QUEUE_SIZE) {
			throw new IllegalArgumentException("The party queue is full.");
		}
		VideoItem validVideo = validateVideo(video);
		room.queue.add(validVideo);
		if (room.currentIndex < 0) {
			room.currentIndex = 0;
			room.currentTime = 0;
			room.playing = true;
		}
	}

	private void removeVideo(Room room, int index) {
		if (index >= room.queue.size()) {
			throw new IllegalArgumentException("That video is no longer in the queue.");
		}
		room.queue.remove(index);
		if (room.queue.isEmpty()) {
			room.currentIndex = -1;
			room.currentTime = 0;
			room.playing = false;
		} else if (index == room.currentIndex) {
			room.currentIndex = Math.min(index, room.queue.size() - 1);
			room.currentTime = 0;
			room.playing = true;
		} else if (index < room.currentIndex) {
			room.currentIndex--;
		}
	}

	private VideoItem validateVideo(VideoItem video) {
		if (video == null || video.url() == null || video.url().length() > 2048
				|| video.title() == null || video.title().isBlank() || video.title().length() > 200
				|| video.type() == null) {
			throw new IllegalArgumentException("The video details are invalid.");
		}
		URI uri;
		try {
			uri = URI.create(video.url());
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("The video URL is invalid.");
		}
		if (uri.getHost() == null || !("http".equalsIgnoreCase(uri.getScheme())
				|| "https".equalsIgnoreCase(uri.getScheme()))) {
			throw new IllegalArgumentException("Only http and https video links can be added.");
		}
		if (!Set.of("youtube", "video", "link").contains(video.type())) {
			throw new IllegalArgumentException("This video type is not supported.");
		}
		return video;
	}

	private int requireIndex(Integer index) {
		if (index == null || index < 0) {
			throw new IllegalArgumentException("The queue selection is invalid.");
		}
		return index;
	}

	private void requireHost(boolean host) {
		if (!host) {
			throw new SecurityException("Only the host can control playback and edit the queue.");
		}
	}

	private PartySnapshot snapshot(Room room) {
		double currentTime = room.currentTime;
		if (room.playing) {
			currentTime += Duration.between(room.lastPlaybackUpdate, Instant.now()).toMillis() / 1000.0;
		}
		return new PartySnapshot(
				List.copyOf(new ArrayList<>(room.queue)),
				room.currentIndex,
				room.playing,
				currentTime,
				room.muted,
				room.participantCount);
	}

	private String generateCode() {
		StringBuilder code = new StringBuilder(6);
		for (int index = 0; index < 6; index++) {
			code.append(CODE_CHARACTERS.charAt(random.nextInt(CODE_CHARACTERS.length())));
		}
		return code.toString();
	}

	private boolean matchesToken(String expected, String provided) {
		if (provided == null) {
			return false;
		}
		return MessageDigest.isEqual(
				expected.getBytes(StandardCharsets.UTF_8),
				provided.getBytes(StandardCharsets.UTF_8));
	}

	public record HostRoom(String code, String hostToken) {
	}

	public record JoinResult(boolean host, PartySnapshot snapshot) {
	}

	private static final class Room {
		private final String hostToken;
		private final List<VideoItem> queue = new ArrayList<>();
		private int currentIndex = -1;
		private boolean playing;
		private double currentTime;
		private boolean muted = true;
		private int participantCount;
		private Instant lastPlaybackUpdate = Instant.now();
		private Instant lastActivity = lastPlaybackUpdate;

		private Room(String hostToken) {
			this.hostToken = hostToken;
		}
	}
}
