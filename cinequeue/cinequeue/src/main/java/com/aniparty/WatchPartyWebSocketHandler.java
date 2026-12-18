package com.aniparty;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class WatchPartyWebSocketHandler extends TextWebSocketHandler {

	private static final Logger LOGGER = LoggerFactory.getLogger(WatchPartyWebSocketHandler.class);
	private static final String ROOM_ATTRIBUTE = "aniparty.roomCode";
	private static final String HOST_ATTRIBUTE = "aniparty.host";

	private final ObjectMapper objectMapper;
	private final WatchPartyService watchPartyService;
	private final ConcurrentMap<String, Set<WebSocketSession>> sessionsByRoom = new ConcurrentHashMap<>();

	public WatchPartyWebSocketHandler(ObjectMapper objectMapper, WatchPartyService watchPartyService) {
		this.objectMapper = objectMapper;
		this.watchPartyService = watchPartyService;
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
		PartyMessage partyMessage;
		try {
			partyMessage = objectMapper.readValue(message.getPayload(), PartyMessage.class);
		} catch (JacksonException exception) {
			sendError(session, "The party message was not valid.");
			return;
		}
		if (partyMessage == null || partyMessage.action() == null) {
			sendError(session, "The party action is missing.");
			return;
		}

		if ("join".equals(partyMessage.action())) {
			joinRoom(session, partyMessage);
			return;
		}

		Object roomAttribute = session.getAttributes().get(ROOM_ATTRIBUTE);
		if (!(roomAttribute instanceof String roomCode)) {
			sendError(session, "Join a party before sending updates.");
			return;
		}

		boolean host = Boolean.TRUE.equals(session.getAttributes().get(HOST_ATTRIBUTE));
		try {
			watchPartyService.update(roomCode, host, partyMessage);
			broadcast(roomCode);
		} catch (IllegalArgumentException | SecurityException exception) {
			sendError(session, exception.getMessage());
		}
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		Object roomAttribute = session.getAttributes().get(ROOM_ATTRIBUTE);
		if (!(roomAttribute instanceof String roomCode)) {
			return;
		}
		Set<WebSocketSession> sessions = sessionsByRoom.get(roomCode);
		if (sessions != null) {
			sessions.remove(session);
			if (sessions.isEmpty()) {
				sessionsByRoom.remove(roomCode, sessions);
			}
		}
		watchPartyService.disconnect(roomCode);
		broadcast(roomCode);
	}

	@Override
	public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
		if (session.isOpen()) {
			session.close(CloseStatus.SERVER_ERROR);
		}
	}

	private void joinRoom(WebSocketSession session, PartyMessage message) throws IOException {
		if (session.getAttributes().containsKey(ROOM_ATTRIBUTE)) {
			sendError(session, "This connection has already joined a party.");
			return;
		}
		String roomCode = message.code() == null ? "" : message.code().trim().toUpperCase(Locale.ROOT);
		WatchPartyService.JoinResult joinResult = watchPartyService.join(roomCode, message.hostToken());
		if (joinResult == null) {
			sendError(session, "Party not found or expired. Ask the host for a fresh invite link.");
			session.close(CloseStatus.NOT_ACCEPTABLE);
			return;
		}
		session.getAttributes().put(ROOM_ATTRIBUTE, roomCode);
		session.getAttributes().put(HOST_ATTRIBUTE, joinResult.host());
		sessionsByRoom.computeIfAbsent(roomCode, ignored -> ConcurrentHashMap.newKeySet()).add(session);
		broadcast(roomCode);
	}

	private void broadcast(String roomCode) {
		PartySnapshot snapshot;
		try {
			snapshot = watchPartyService.snapshot(roomCode);
		} catch (IllegalArgumentException exception) {
			return;
		}
		Set<WebSocketSession> sessions = sessionsByRoom.get(roomCode);
		if (sessions == null) {
			return;
		}
		for (WebSocketSession session : sessions) {
			Map<String, Object> payload = new LinkedHashMap<>();
			payload.put("type", "snapshot");
			payload.put("host", Boolean.TRUE.equals(session.getAttributes().get(HOST_ATTRIBUTE)));
			payload.put("state", snapshot);
			send(session, payload);
		}
	}

	private void sendError(WebSocketSession session, String message) {
		send(session, Map.of("type", "error", "message", message));
	}

	private void send(WebSocketSession session, Map<String, Object> payload) {
		try {
			String json = objectMapper.writeValueAsString(payload);
			synchronized (session) {
				if (session.isOpen()) {
					session.sendMessage(new TextMessage(json));
				}
			}
		} catch (IllegalStateException exception) {
			LOGGER.debug("Skipped an update for a WebSocket session that closed during broadcast.");
		} catch (IOException | JacksonException exception) {
			LOGGER.warn("Could not send a watch-party update.", exception);
			if (session.isOpen()) {
				try {
					session.close(CloseStatus.SERVER_ERROR);
				} catch (IOException closeException) {
					LOGGER.debug("Could not close the failed watch-party connection.", closeException);
				}
			}
		}
	}
}
