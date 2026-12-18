# HTTP and WebSocket API

## HTTP

### `GET /`

Creates or restores a host room for the browser session, or identifies the request as a guest join.

Query parameter:

| Parameter | Required | Description |
| --- | --- | --- |
| `party` | No | Six-character room code |

Behavior:

- No `party` parameter: host session.
- A `party` parameter: guest session.
- The response is Thymeleaf page `index.html`.
- The host token is included in the rendered host page state but is not included in guest state.

Example:

```text
GET /?party=AB2CD3
```

## WebSocket

Endpoint:

```text
ws://<host>:<port>/ws/watch-party
wss://<host>:<port>/ws/watch-party
```

The server chooses `ws` or `wss` automatically based on the browser page scheme.

### Join

Host join:

```json
{
  "action": "join",
  "code": "AB2CD3",
  "hostToken": "uuid-host-token"
}
```

Guest join:

```json
{
  "action": "join",
  "code": "AB2CD3"
}
```

### Add a video

```json
{
  "action": "add",
  "video": {
    "url": "https://example.com/video.mp4",
    "type": "video",
    "id": null,
    "title": "Movie"
  }
}
```

YouTube example:

```json
{
  "action": "add",
  "video": {
    "url": "https://youtu.be/abcdefghijk",
    "type": "youtube",
    "id": "abcdefghijk",
    "title": "YouTube video · abcdefghijk"
  }
}
```

### Select a video

Host only:

```json
{
  "action": "select",
  "index": 1
}
```

### Remove a video

Host only:

```json
{
  "action": "remove",
  "index": 0
}
```

### Clear the queue

Host only:

```json
{
  "action": "clear"
}
```

### Update playback

Host only:

```json
{
  "action": "playback",
  "playing": true,
  "currentTime": 42.5,
  "muted": false
}
```

## Server Messages

### Snapshot

```json
{
  "type": "snapshot",
  "host": true,
  "state": {
    "queue": [],
    "currentIndex": -1,
    "playing": false,
    "currentTime": 0.0,
    "muted": true,
    "participantCount": 1
  }
}
```

The `host` field describes the receiving session. Every room participant receives a room snapshot, while the `host` field differs by session.

### Error

```json
{
  "type": "error",
  "message": "Only the host can control playback and edit the queue."
}
```

Examples include invalid joins, invalid URLs, queue limits, unauthorized playback controls, missing queue state, and unknown actions.

