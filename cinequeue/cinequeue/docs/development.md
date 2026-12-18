# Development and Operations

## Project Layout

```text
src/
  main/
    java/com/aniparty/
      AnipartyApplication.java
      HomeController.java
      PartyMessage.java
      PartySnapshot.java
      SecurityConfiguration.java
      VideoItem.java
      WatchPartyService.java
      WatchPartyWebSocketConfiguration.java
      WatchPartyWebSocketHandler.java
    resources/
      static/
        app.js
        styles.css
      templates/
        index.html
  test/
    java/com/aniparty/
      AnipartyApplicationTests.java
      WatchPartyServiceTests.java
      WatchPartyWebSocketTests.java
docs/
.mvn/wrapper/
pom.xml
mvnw
mvnw.cmd
```

## Build Commands

Compile and test:

```powershell
.\mvnw.cmd clean test
```

Compile application and tests:

```powershell
.\mvnw.cmd clean test-compile
```

Build the executable JAR:

```powershell
.\mvnw.cmd clean package
```

Run the JAR:

```powershell
java -jar target\aniparty-0.0.1-SNAPSHOT.jar
```

## Test Coverage

The current suite contains six tests:

- Spring application context startup.
- Guest room addition and shared queue behavior.
- Guest restriction for host-only actions.
- Queue-index synchronization after removal.
- HTTP page identity for hosts and guests.
- WebSocket queue and playback synchronization.

Tests use JUnit 5 and Spring Boot Test. WebSocket tests start a random local port and connect over real HTTP and WebSocket transports.

## Cleanup Summary

The following nonfunctional or generated items were removed during project cleanup:

- Maven `target/` build output.
- `HELP.md`, Spring Initializr's unused help file.
- The unused `application.properties` file.
- The JPA and PostgreSQL dependencies.
- Validation starter dependencies.
- DevTools runtime dependency.
- Thymeleaf Spring Security extras.
- Unused JPA and Thymeleaf test starter dependencies.
- One unused Java import.
- Generated modernization plan, progress, summary, and log files.

These removals do not add or remove application features. The project has no database configuration and stores all state in memory.

## Configuration

No application configuration file is currently required.

Spring Boot defaults are used, including:

- Default HTTP port `8080`.
- In-process Tomcat server.
- Application name derived from the project name.
- Spring Security permit-all rule.

## LAN and Browser Access

The server page calculates an invite origin by checking the local request address and LAN interfaces. If the request reaches through a loopback address, it selects a site-local IPv4 address.

Useful URL patterns:

```text
http://localhost:8080/
http://<LAN-IP>:8080/
http://<LAN-IP>:8080/?party=<CODE>
```

YouTube playback requires internet access and may be affected by embedding restrictions. Direct media playback requires a reachable HTTP or HTTPS URL.

## Operational Notes

- State is volatile and is lost on restart.
- Rooms expire only after inactivity and no participants.
- Scheduled cleanup runs every 60 seconds.
- WebSocket clients reconnect after two seconds.
- Host privilege depends on possession of the host token.
- Browser autoplay and embedded-media restrictions may require user interaction.
