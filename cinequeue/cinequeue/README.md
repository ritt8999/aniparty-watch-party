# Aniparty

Aniparty is a local-network synchronized watch-party application. A host creates a party, shares a six-character invite code or link, and participants join through a real-time WebSocket connection.

## Features

- Create a host room or join an existing room.
- Share a generated invite link.
- Add YouTube, direct video, and external links to a shared queue.
- Control playback only as the host.
- Allow guests to add videos.
- Synchronize playing state, position, and mute state.
- Reconnect automatically after WebSocket disconnections.
- Remove inactive rooms after 30 minutes.
- Detect LAN addresses for usable invite links.

## Technology

| Area | Technology |
| --- | --- |
| Language | Java 25 |
| Framework | Spring Boot 4.2.0 |
| Web server | Spring MVC and embedded Tomcat |
| UI rendering | Thymeleaf |
| Real-time transport | Spring WebSocket |
| Frontend | HTML, CSS, vanilla JavaScript |
| JSON | Spring Boot Jackson |
| Security | Spring Security permit-all configuration |
| Build | Maven Wrapper 3.10.2 |
| Testing | JUnit 5, Spring Boot Test |

The application is intentionally in-memory: parties are stored in `WatchPartyService` and are lost when the server restarts. It does not use a database.

## Run Locally

### Requirements

- JDK 25
- Optional network access for YouTube and direct media URLs

### Windows

```powershell
.\mvnw.cmd spring-boot:run
```

### macOS/Linux

```bash
./mvnw spring-boot:run
```

Open `http://localhost:8080/`.

The first visitor automatically becomes the host. Open the generated invite link in another browser or device to join as a guest.

## Build and Test

```powershell
.\mvnw.cmd clean test
```

The suite validates application startup, party service behavior, HTTP rendering, and WebSocket synchronization.

## Documentation

- [Architecture](docs/architecture.md)
- [HTTP and WebSocket API](docs/api.md)
- [Domain model](docs/domain-model.md)
- [Development and operations](docs/development.md)

