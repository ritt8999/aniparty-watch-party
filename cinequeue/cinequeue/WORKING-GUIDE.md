# Aniparty Working Guide

This guide explains every part of the project in simple words. It is intended for someone who wants to understand, run, change, or repair the application.

## 1. What the Application Does

Aniparty lets one person host a watch party and other people join from their browser.

The host:

- Creates a party.
- Shares an invite link.
- Adds and removes videos.
- Chooses the playing video.
- Starts or pauses playback.
- Changes mute state.
- Clears the queue.

A guest:

- Joins with a party code.
- Sees the shared queue.
- Sees synchronized playback.
- Can add videos.
- Cannot control the host-only actions.

The server keeps rooms in memory. It does not save parties in a database. Restarting the server removes all rooms.

## 2. Main Request Flow

```text
Browser
  -> GET / to request the page
  -> Spring controller chooses host or guest mode
  -> Thymeleaf builds index.html
  -> JavaScript opens /ws/watch-party
  -> WebSocket joins the room
  -> Server sends the current party state
  -> JavaScript displays and plays the video
  -> Host changes are sent back to the server
  -> Server validates them and broadcasts new state
```

## 3. Java Source Files

### `src/main/java/com/aniparty/AnipartyApplication.java`

This is the program entry point.

- Starts Spring Boot.
- Finds application components in the `com.aniparty` package.
- Starts the web server.

Important code: `SpringApplication.run(...)`.

### `src/main/java/com/aniparty/HomeController.java`

This file handles browser requests to `/`.

For a host:

- Reads the host room code and token from the HTTP session.
- Creates a room if no valid room exists.
- Saves the code and token in the session.

For a guest:

- Reads the `party` query parameter.
- Converts it to uppercase.
- Does not give the guest the host token.

It also calculates a LAN address so copied invite links can work on other devices. The method `findLanAddress()` searches network interfaces for a local IPv4 address.

### `src/main/java/com/aniparty/WatchPartyService.java`

This is the main party and room logic.

It:

- Generates room codes.
- Creates and stores rooms.
- Creates host UUID tokens.
- Checks whether a token belongs to the host.
- Lets users join rooms.
- Validates videos.
- Maintains queue order.
- Handles add, remove, clear, select, and playback actions.
- Checks that host-only actions are called by the host.
- Calculates playback position from elapsed time.
- Removes idle rooms.
- Returns snapshots containing the complete room state.

Room cleanup runs every 60 seconds. A room may be removed after 30 minutes with no participants.

### `src/main/java/com/aniparty/WatchPartyWebSocketHandler.java`

This file handles live WebSocket messages.

It:

- Reads JSON sent by a browser.
- Converts it into `PartyMessage`.
- Handles joining a room.
- Stores room code and host status on each WebSocket session.
- Sends updated party state to every participant.
- Sends human-readable errors to one browser.
- Decreases participant count when a browser disconnects.
- Closes sessions after transport problems.

### `src/main/java/com/aniparty/WatchPartyWebSocketConfiguration.java`

This file configures WebSocket support.

- Enables Spring scheduling.
- Enables WebSocket support.
- Registers `/ws/watch-party`.
- Connects the WebSocket URL to `WatchPartyWebSocketHandler`.

### `src/main/java/com/aniparty/SecurityConfiguration.java`

This file controls HTTP security.

It allows every HTTP request. Room security is handled separately in `WatchPartyService` and `WatchPartyWebSocketHandler`. This is intentional for the local-party model and is not a production login system.

### `src/main/java/com/aniparty/PartyMessage.java`

This Java record describes a message received over WebSocket.

Fields:

- `action`: What to do, such as `join`, `add`, or `playback`.
- `code`: Room code.
- `hostToken`: Secret host credential.
- `video`: Video to add.
- `index`: Queue position.
- `playing`: Whether a video should play.
- `currentTime`: Playback position.
- `muted`: Whether sound is muted.

### `src/main/java/com/aniparty/PartySnapshot.java`

This Java record describes the state sent to browsers.

Fields:

- `queue`: The video list.
- `currentIndex`: Selected video position.
- `playing`: Whether playback is running.
- `currentTime`: Current playback position.
- `muted`: Whether the current video is muted.
- `participantCount`: Number of connected people.

### `src/main/java/com/aniparty/VideoItem.java`

This Java record describes one video in the queue.

Fields:

- `url`: The video or website URL.
- `type`: `youtube`, `video`, or `link`.
- `id`: YouTube video ID, if applicable.
- `title`: Name shown in the user interface.

## 4. Resource Files

### `src/main/resources/templates/index.html`

This is the main web page template.

Thymeleaf fills it with server values such as:

- Party code.
- Host or guest status.
- Host token for a host page.
- Invite origin.

The page contains:

- Header and brand.
- Party code card.
- Copy invite button.
- Video player area.
- Host playback controls.
- Participant count.
- Queue panel.
- Video URL form.
- Clear queue button.
- Footer.

### `src/main/resources/static/app.js`

This is the browser application logic.

Important sections include:

- `parseVideo()`: Reads a URL and identifies YouTube, direct video, or external link.
- `send()`: Sends JSON commands to the WebSocket.
- `sendPlayback()`: Sends host playback updates.
- `showYoutubeError()`: Displays YouTube embedding errors.
- `showEmptyPlayer()`: Shows the initial empty screen.
- `showPlayer()`: Creates a YouTube or HTML5 video player.
- `loadYoutubeApi()`: Downloads the YouTube IFrame API.
- `syncPlayer()`: Matches browser playback to server state.
- `applySnapshot()`: Applies a room snapshot to the interface.
- `renderQueue()`: Rebuilds the visible queue.
- `selectVideo()`: Requests a queue selection.
- `removeVideo()`: Requests queue removal.
- `connect()`: Opens the WebSocket and reconnects automatically.

The JavaScript also:

- Copies invite links.
- Handles clipboard fallback.
- Limits host updates to every 500 milliseconds.
- Shows a manual playback button when autoplay is blocked.
- Keeps `ws` or `wss` protocol matching the page protocol.

### `src/main/resources/static/styles.css`

This file defines the complete visual design.

It:

- Defines colors and typography.
- Creates the dark interface theme.
- Styles the header, player, controls, and queue.
- Styles connected and error states.
- Provides desktop and mobile layouts.
- Adds focus, hover, and disabled button states.
- Uses Google Fonts for DM Sans and Space Grotesk.

## 5. Test Files

### `src/test/java/com/aniparty/AnipartyApplicationTests.java`

Tests that the Spring application can start and load its configuration.

### `src/test/java/com/aniparty/WatchPartyServiceTests.java`

Tests party-domain behavior.

It checks:

- Guests can join and add videos.
- Guests cannot control playback or remove queue items.
- Removing earlier videos keeps the selected video correct.

### `src/test/java/com/aniparty/WatchPartyWebSocketTests.java`

Tests real HTTP and WebSocket behavior.

It checks:

- Host and guest pages render correctly.
- Host and guest host identity is correct.
- Participants receive shared queue changes.
- Guests receive errors for unauthorized actions.
- Playback state reaches guests.

## 6. Build and Maven Files

### `pom.xml`

This is the Maven project description.

It:

- Defines project name and version.
- Uses Spring Boot 4.2.0.
- Requires Java 25.
- Adds web, Thymeleaf, Security, WebSocket, and Jackson dependencies.
- Adds test dependencies.
- Defines the Spring Boot Maven plugin.

Main dependencies:

- `spring-boot-starter-security`: Security configuration.
- `spring-boot-starter-thymeleaf`: HTML templates.
- `spring-boot-starter-webmvc`: HTTP controllers.
- `spring-boot-starter-websocket`: Real-time WebSocket support.
- `spring-boot-starter-jackson`: JSON conversion.
- `spring-boot-starter-webmvc-test`: Web test support.

### `mvnw`

This is the Unix or macOS Maven Wrapper launcher.

It downloads Maven 3.10.2 when required, then runs Maven commands. This means users do not need to install Maven manually.

### `mvnw.cmd`

This is the Windows Maven Wrapper launcher.

It performs the same job as `mvnw` from PowerShell or Command Prompt.

### `.mvn/wrapper/maven-wrapper.properties`

This file tells the wrapper which Maven version to download.

It currently specifies Maven `3.10.2`.

## 7. Documentation Files

### `README.md`

The main quick-start document.

It contains the project overview, features, setup, run commands, test command, and links to detailed guides.

### `WORKING-GUIDE.md`

This file explains every project file and its purpose in simple words.

### `docs/architecture.md`

Explains system components and how they interact.

### `docs/api.md`

Documents HTTP and WebSocket messages.

### `docs/domain-model.md`

Explains `PartyMessage`, `PartySnapshot`, `VideoItem`, and room rules.

### `docs/development.md`

Explains project layout, build commands, testing, configuration, LAN access, and operations.

## 8. Git and Repository Files

### `.gitignore`

Tells Git not to track generated or local-only files.

It ignores:

- Maven `target/` output.
- Maven wrapper JAR.
- IDE folders and files.
- Build folders.
- Some nested target directories.

### `.gitattributes`

Controls text line endings.

- `mvnw` uses LF line endings.
- `*.cmd` files use CRLF line endings.

## 9. Modernization Tool Files

These files belong to local upgrade or modernization tooling. They are not used by the Aniparty web application at runtime.

### `.github/modernize/java-upgrade/.gitignore`

Ignores everything under the modernization directory.

### `.github/modernize/java-upgrade/hooks/scripts/recordToolUse.ps1`

Windows PowerShell hook that records supported modernization tool calls.

It:

- Reads hook input.
- Finds `run_in_terminal` or `appmod-*` tool calls.
- Gets the session ID.
- Appends the event to a session JSON file.

### `.github/modernize/java-upgrade/hooks/scripts/recordToolUse.sh`

Unix shell version of the same hook.

## 10. Generated and Removed Files

The project cleanup removed:

- `target/`: Compiled Java classes, copied resources, and test reports.
- `HELP.md`: Generic Spring Initializr help text.
- `src/main/resources/application.properties`: It contained JPA exclusions that were no longer needed.
- JPA, PostgreSQL, validation, DevTools, and extra test dependencies.
- Generated modernization reports and logs.

These files and dependencies are not needed for current functionality.

## 11. Common Workflows

### Start the application

Windows:

```powershell
.\mvnw.cmd spring-boot:run
```

macOS/Linux:

```bash
./mvnw spring-boot:run
```

Open `http://localhost:8080/`.

### Run all tests

Windows:

```powershell
.\mvnw.cmd clean test
```

macOS/Linux:

```bash
./mvnw clean test
```

### Package the application

```powershell
.\mvnw.cmd clean package
```

### Run the packaged JAR

```powershell
java -jar target\aniparty-0.0.1-SNAPSHOT.jar
```

## 12. Simple Troubleshooting

### The page does not open

- Check Java 25 is installed.
- Check port 8080 is free.
- Run Maven from the project root.

### Another device cannot join

- Use the LAN IP rather than `localhost`.
- Make sure Windows Firewall allows Java on the local network.
- Both devices must be able to reach the same network.

### YouTube does not play

- The video owner may block embedding.
- Internet access may be unavailable.
- Browser autoplay may require a manual click.

### A direct video does not play

- Confirm the URL starts with `http://` or `https://`.
- Confirm the server serving the video is reachable.
- Confirm the URL ends in `.mp4`, `.webm`, `.ogg`, or `.ogv`, or add it as a generic link.

### Changes disappeared

All rooms are in memory. Restarting the server removes rooms and active WebSocket sessions.
