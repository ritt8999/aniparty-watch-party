# Domain Model

## `WatchPartyService.HostRoom`

Represents a room identity and host credential.

| Field | Type | Description |
| --- | --- | --- |
| `code` | `String` | Six-character party code |
| `hostToken` | `String` | Secret UUID used to authenticate the host |

## `WatchPartyService.JoinResult`

Returned after a successful party join.

| Field | Type | Description |
| --- | --- | --- |
| `host` | `boolean` | Whether the joining socket is authorized as host |
| `snapshot` | `PartySnapshot` | Current queue and playback state |

## `PartySnapshot`

The complete state broadcast to participants.

| Field | Type | Description |
| --- | --- | --- |
| `queue` | `List<VideoItem>` | Ordered videos |
| `currentIndex` | `int` | Selected queue item, or `-1` |
| `playing` | `boolean` | Whether playback is active |
| `currentTime` | `double` | Estimated playback position in seconds |
| `muted` | `boolean` | Whether media is muted |
| `participantCount` | `int` | Connected participants |

Playback position includes elapsed time while `playing` is true.

## `VideoItem`

Describes a queue entry.

| Field | Type | Constraints |
| --- | --- | --- |
| `url` | `String` | HTTP or HTTPS, maximum 2048 characters |
| `type` | `String` | `youtube`, `video`, or `link` |
| `id` | `String` | YouTube ID when type is `youtube`; otherwise may be `null` |
| `title` | `String` | Required, maximum 200 characters |

## `PartyMessage`

The JSON command envelope used over WebSocket.

| Field | Type | Used by |
| --- | --- | --- |
| `action` | `String` | Every command |
| `code` | `String` | `join` |
| `hostToken` | `String` | `join` |
| `video` | `VideoItem` | `add` |
| `index` | `Integer` | `remove` or `select` |
| `playing` | `Boolean` | `playback` |
| `currentTime` | `Double` | `playback` |
| `muted` | `Boolean` | `playback` |

## Room Rules

- Maximum queue size: 100 items.
- Room code length: six characters.
- Room code character set excludes ambiguous characters.
- Invalid, expired, or unknown codes are rejected.
- Empty queue state uses `currentIndex = -1`.
- Adding the first video selects it and starts playback.
- Removing the selected item selects the next item, or the previous valid item.
- Guest playback and queue-management actions are rejected.
- Adding a video is available to both hosts and guests.

