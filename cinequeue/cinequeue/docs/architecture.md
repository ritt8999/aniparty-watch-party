# Architecture

## System Overview

Aniparty is a server-rendered Spring Boot application with a vanilla JavaScript client. The server owns party state and authorization decisions. The browser owns media playback and periodically reports host playback state to the server.

```text
Browser Host
    |
    | HTTP GET /
    | WebSocket /ws/watch-party
    v
Spring MVC Controller / WebSocket Handler
    |
    v
WatchPartyService (in-memory room state)
    |
    v
WebSocket broadcast to room participants
```

## Runtime Components

### Application entry point

`AnipartyApplication` starts Spring Boot and component scanning.

### HTTP page controller

`HomeController`:

- Creates or reuses the host room.
- Stores the room code and host token in the HTTP session.
- Reads the `party` query parameter for guest joins.
- Detects a LAN address for the shareable invite origin.
- Renders `index.html` through Thymeleaf.

### WebSocket configuration

`WatchPartyWebSocketConfiguration` enables scheduling and WebSocket support, then registers `WatchPartyWebSocketHandler` at `/ws/watch-party`.

### WebSocket handler

`WatchPartyWebSocketHandler`:

- Parses incoming JSON with Jackson.
- Joins participants to rooms.
- Stores room code and host status on each WebSocket session.
- Delegates updates to `WatchPartyService`.
- Broadcasts snapshots to every session in a room.
- Handles disconnects and transport errors.

### Party service

`WatchPartyService` is the domain and authorization boundary:

- Generates collision-resistant six-character room codes.
- Generates UUID host tokens.
- Compares host tokens in constant time.
- Holds active rooms in a concurrent map.
- Synchronizes room state during updates.
- Advances playback time based on elapsed wall-clock time.
- Limits each queue to 100 videos.
- Removes idle rooms after 30 minutes when no participants remain.

### Frontend

`app.js`:

- Parses YouTube and direct media links.
- Creates HTML5 video or YouTube IFrame players.
- Sends host playback updates every 500 milliseconds.
- Applies server snapshots to the local player.
- Reconnects to WebSocket with a two-second delay.
- Copies an invite URL to the clipboard with a fallback.

`styles.css` contains the complete responsive dark UI and player states.

## Security Model

HTTP endpoints permit all users. Room capabilities are enforced by the server:

- A valid room code is required for guest joins.
- A valid host token is required to claim host privileges.
- Server-side `host` checks protect remove, clear, select, and playback actions.
- Any participant can add a video.
- Host tokens are not returned in guest pages or WebSocket guest broadcasts.

This model is suitable for a trusted local-party experience, not public production authentication.

## Data Lifecycle

Data exists only in server memory:

- Room state remains until all participants leave and the room ages out.
- Idle cleanup runs every 60 seconds and removes rooms inactive for 30 minutes.
- Disconnecting one socket decreases the room participant count.
- Restarting the server invalidates all rooms and host tokens.
- No SQL, JPA, cache, or persistent storage dependency is used.

