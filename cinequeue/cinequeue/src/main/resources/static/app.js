(() => {
	const SYNC_TOLERANCE_SECONDS = 0.75;
	const PLAYBACK_UPDATE_INTERVAL_MS = 500;
	const form = document.getElementById('add-form');
	const input = document.getElementById('video-url');
	const hint = document.getElementById('form-hint');
	const list = document.getElementById('queue-list');
	const count = document.getElementById('queue-count');
	const clearButton = document.getElementById('clear-queue');
	const playerFrame = document.getElementById('player-frame');
	const nowPlaying = document.getElementById('now-playing-title');
	const playButton = document.getElementById('toggle-play');
	const muteButton = document.getElementById('toggle-mute');
	const playingIndicator = document.querySelector('.playing-indicator');
	const body = document.body;
	const partyCode = body.dataset.partyCode;
	const hostToken = body.dataset.hostToken;
	const inviteOrigin = body.dataset.inviteOrigin;
	const status = document.getElementById('connection-status');
	const participantCount = document.getElementById('participant-count');
	const partyNote = document.getElementById('party-note');
	const queue = [];
	let currentIndex = -1;
	let isPlaying = false;
	let isMuted = true;
	let isHost = body.dataset.host === 'true';
	let currentPlayer = null;
	let youtubeApiPromise = null;
	let socket = null;
	let reconnectTimer = null;
	let lastPlaybackSentAt = 0;
	let youtubeTime = 0;
	let lastPartyState = null;
	let autoplayTimer = null;
	let localPlaybackBlocked = false;

	function parseVideo(url) {
		let parsed;
		try {
			parsed = new URL(url);
		} catch {
			return null;
		}
		if (!['http:', 'https:'].includes(parsed.protocol)) return null;

		const host = parsed.hostname.toLowerCase().replace(/^www\./, '');
		let youtubeId = null;
		if (host === 'youtu.be') youtubeId = parsed.pathname.split('/').filter(Boolean)[0];
		if (host === 'youtube.com' || host === 'm.youtube.com' || host === 'music.youtube.com') {
			youtubeId = parsed.searchParams.get('v');
			const pathParts = parsed.pathname.split('/').filter(Boolean);
			if (!youtubeId && ['embed', 'shorts', 'live'].includes(pathParts[0])) youtubeId = pathParts[1];
		}
		if (youtubeId && /^[\w-]{11}$/.test(youtubeId)) {
			return { url: parsed.href, type: 'youtube', id: youtubeId, title: `YouTube video · ${youtubeId}` };
		}
		if (/\.(mp4|webm|ogg|ogv)(?:$|[?#])/i.test(parsed.href)) {
			const fileName = decodeURIComponent(parsed.pathname.split('/').pop() || 'Video');
			return { url: parsed.href, type: 'video', title: fileName };
		}
		return { url: parsed.href, type: 'link', title: parsed.hostname };
	}

	function send(message) {
		if (socket?.readyState === WebSocket.OPEN) socket.send(JSON.stringify(message));
	}

	function playbackTime() {
		if (currentPlayer?.type === 'video') return currentPlayer.element.currentTime || 0;
		if (currentPlayer?.type === 'youtube' && currentPlayer.ready) {
			youtubeTime = currentPlayer.player.getCurrentTime() || 0;
			return youtubeTime;
		}
		return 0;
	}

	function sendPlayback(force = false) {
		if (!isHost || !currentPlayer || currentPlayer.type === 'link') return;
		const now = Date.now();
		if (!force && now - lastPlaybackSentAt < PLAYBACK_UPDATE_INTERVAL_MS) return;
		lastPlaybackSentAt = now;
		send({
			action: 'playback',
			playing: isPlaying,
			currentTime: playbackTime(),
			muted: isMuted
		});
	}

	function setPlaying(playing) {
		isPlaying = playing;
		playingIndicator.classList.toggle('is-playing', playing);
		playButton.textContent = playing ? 'Ⅱ' : '▶';
		playButton.setAttribute('aria-label', playing ? 'Pause video' : 'Play video');
		if (playing) {
			window.clearTimeout(autoplayTimer);
			autoplayTimer = null;
			hidePlaybackGate();
		}
	}

	function hidePlaybackGate() {
		document.getElementById('playback-gate')?.remove();
	}

	function showPlaybackGate() {
		if (document.getElementById('playback-gate')) return;
		const gate = document.createElement('button');
		gate.id = 'playback-gate';
		gate.className = 'playback-gate';
		gate.type = 'button';
		gate.textContent = 'Tap to start synchronized playback';
		gate.addEventListener('click', () => {
			if (currentPlayer?.type === 'video') {
				const video = currentPlayer.element;
				if (lastPartyState && Number.isFinite(lastPartyState.currentTime)) {
					video.currentTime = lastPartyState.currentTime;
				}
				video.muted = lastPartyState?.muted ?? true;
				localPlaybackBlocked = false;
				requestDirectPlayback(video);
			} else if (currentPlayer?.type === 'youtube' && currentPlayer.ready) {
				if (lastPartyState && Number.isFinite(lastPartyState.currentTime)) {
					currentPlayer.player.seekTo(lastPartyState.currentTime, true);
				}
				if (lastPartyState?.muted) currentPlayer.player.mute();
				else currentPlayer.player.unMute();
				currentPlayer.player.playVideo();
			}
		});
		playerFrame.append(gate);
	}

	function requestDirectPlayback(video) {
		video.play().catch(() => {
			localPlaybackBlocked = true;
			hint.textContent = 'Autoplay was blocked. Tap the player to join synchronized playback.';
			showPlaybackGate();
		});
	}

	function scheduleAutoplayCheck(state) {
		if (!state.playing || currentPlayer?.type !== 'youtube') {
			window.clearTimeout(autoplayTimer);
			autoplayTimer = null;
			return;
		}
		if (autoplayTimer !== null) return;
		const player = currentPlayer;
		autoplayTimer = window.setTimeout(() => {
			autoplayTimer = null;
			if (currentPlayer === player && lastPartyState?.playing && !isPlaying) {
				hint.textContent = 'Autoplay was blocked. Tap the player to join synchronized playback.';
				showPlaybackGate();
			}
		}, 2500);
	}

	function showYoutubeError(errorCode) {
		const unavailableMessage = errorCode === 101 || errorCode === 150
			? 'The video owner does not allow this video to play in an embedded player.'
			: errorCode === 100
				? 'This video is private, removed, or unavailable to embedded players.'
				: `YouTube rejected embedded playback (error ${errorCode || 'unknown'}).`;
		const fallback = document.createElement('div');
		fallback.className = 'player-empty';
		const heading = document.createElement('h2');
		heading.textContent = 'This video cannot play here';
		const description = document.createElement('p');
		description.textContent = unavailableMessage;
		const link = document.createElement('a');
		link.href = currentPlayer.url;
		link.target = '_blank';
		link.rel = 'noopener noreferrer';
		link.className = 'primary-button';
		link.textContent = 'Watch on YouTube';
		fallback.append(heading, description, link);
		playerFrame.replaceChildren(fallback);
		hint.textContent = unavailableMessage;
		hint.classList.add('is-error');
		setPlaying(false);
	}

	function showEmptyPlayer() {
		playerFrame.replaceChildren();
		const empty = document.createElement('div');
		empty.className = 'player-empty';
		empty.innerHTML = '<div class="empty-art" aria-hidden="true"><span>▶</span></div><p class="eyebrow">THE SCREEN IS YOURS</p><h2>Queue up your first video</h2><p>Paste a YouTube or direct video link to get the party started.</p><button class="primary-button" id="focus-link" type="button">＋ Add a video</button>';
		playerFrame.append(empty);
		nowPlaying.textContent = 'Nothing playing yet';
		playButton.disabled = true;
		muteButton.disabled = true;
		setPlaying(false);
	}

	function showPlayer(item, state) {
		playerFrame.replaceChildren();
		window.clearTimeout(autoplayTimer);
		autoplayTimer = null;
		currentPlayer = null;
		localPlaybackBlocked = false;
		nowPlaying.textContent = item.title;
		playButton.disabled = item.type === 'link' || !isHost;
		muteButton.disabled = item.type === 'link' || !isHost;
		isMuted = true;
		muteButton.textContent = '◌';
		setPlaying(false);
		hint.classList.remove('is-error');

		if (item.type === 'youtube') {
			const container = document.createElement('div');
			container.className = 'youtube-player';
			playerFrame.append(container);
			const playerState = { type: 'youtube', player: null, ready: false, synced: false, url: item.url };
			currentPlayer = playerState;
			hint.textContent = 'Playback is synchronized with the host.';
			loadYoutubeApi().then(YT => {
				if (currentPlayer !== playerState) return;
				playerState.player = new YT.Player(container, {
					width: '100%',
					height: '100%',
					videoId: item.id,
					playerVars: {
						autoplay: 1,
						controls: isHost ? 1 : 0,
						disablekb: isHost ? 0 : 1,
						playsinline: 1,
						origin: window.location.origin
					},
					events: {
						onReady: event => {
							if (currentPlayer !== playerState) return;
							playerState.ready = true;
							if (lastPartyState) syncPlayer(lastPartyState);
						},
						onStateChange: event => {
							if (currentPlayer !== playerState) return;
							if (event.data === YT.PlayerState.PLAYING) {
								youtubeTime = event.target.getCurrentTime() || 0;
								setPlaying(true);
								sendPlayback(true);
							} else if (event.data === YT.PlayerState.PAUSED || event.data === YT.PlayerState.ENDED) {
								setPlaying(false);
								sendPlayback(true);
							}
						},
						onError: event => {
							if (currentPlayer === playerState) showYoutubeError(event.data);
						}
					}
				});
			}).catch(() => {
				if (currentPlayer !== playerState) return;
				hint.textContent = 'The YouTube player could not load. Check your internet connection and try again.';
				hint.classList.add('is-error');
			});
			return;
		}

		if (item.type === 'video') {
			const video = document.createElement('video');
			video.src = item.url;
			video.controls = isHost;
			video.playsInline = true;
			video.preload = 'metadata';
			video.autoplay = true;
			video.muted = true;
			video.addEventListener('play', () => {
				localPlaybackBlocked = false;
				setPlaying(true);
				sendPlayback(true);
			});
			video.addEventListener('pause', () => {
				setPlaying(false);
				sendPlayback(true);
			});
			video.addEventListener('timeupdate', () => sendPlayback());
			video.addEventListener('seeked', () => sendPlayback(true));
			video.addEventListener('volumechange', () => {
				isMuted = video.muted;
				muteButton.textContent = isMuted ? '◌' : '◖';
				sendPlayback(true);
			});
			video.addEventListener('error', () => {
				setPlaying(false);
				hidePlaybackGate();
				hint.textContent = 'This video could not be loaded. Check that the direct video URL is reachable.';
				hint.classList.add('is-error');
			});
			playerFrame.append(video);
			currentPlayer = { type: 'video', element: video };
			hint.textContent = 'Playback is synchronized with the host.';
			setPlaying(false);
			const startWhenReady = () => {
				if (state?.playing) {
					requestDirectPlayback(video);
				}
			};
			if (video.readyState >= HTMLMediaElement.HAVE_FUTURE_DATA) {
				startWhenReady();
			} else {
				video.addEventListener('canplay', startWhenReady, { once: true });
			}
			return;
		}

		const message = document.createElement('div');
		message.className = 'player-empty';
		message.innerHTML = '<div class="empty-art" aria-hidden="true"><span>↗</span></div><p class="eyebrow">LINK ADDED TO THE QUEUE</p><h2>This site can’t be embedded here</h2><p>Open the video on its original site, or try a YouTube or direct video link.</p>';
		playerFrame.append(message);
		setPlaying(false);
	}

	function loadYoutubeApi() {
		if (window.YT?.Player) return Promise.resolve(window.YT);
		if (youtubeApiPromise) return youtubeApiPromise;
		youtubeApiPromise = new Promise((resolve, reject) => {
			const previousCallback = window.onYouTubeIframeAPIReady;
			window.onYouTubeIframeAPIReady = () => {
				if (typeof previousCallback === 'function') previousCallback();
				resolve(window.YT);
			};
			const script = document.createElement('script');
			script.src = 'https://www.youtube.com/iframe_api';
			script.async = true;
			script.onerror = () => reject(new Error('YouTube IFrame API failed to load.'));
			document.head.append(script);
		});
		return youtubeApiPromise;
	}

	function syncPlayer(state) {
		if (!currentPlayer || currentPlayer.type === 'link') return;
		isMuted = state.muted;
		muteButton.textContent = isMuted ? '◌' : '◖';
		if (currentPlayer.type === 'video') {
			const video = currentPlayer.element;
			video.muted = state.muted;
			if (Number.isFinite(state.currentTime) && Math.abs(video.currentTime - state.currentTime) > 1.5) {
				if (video.readyState >= HTMLMediaElement.HAVE_METADATA) {
					try {
						video.currentTime = state.currentTime;
					} catch {
						video.addEventListener('loadedmetadata', () => {
							try {
								video.currentTime = state.currentTime;
							} catch {
								// The browser rejected the timestamp for this media source.
							}
						}, { once: true });
					}
				} else {
					video.addEventListener('loadedmetadata', () => {
						try {
							video.currentTime = state.currentTime;
						} catch {
							// The browser rejected the timestamp for this media source.
						}
					}, { once: true });
				}
			}
			if (state.playing && video.paused && !localPlaybackBlocked) requestDirectPlayback(video);
			if (!state.playing && !video.paused) video.pause();
		} else if (currentPlayer.ready) {
			const player = currentPlayer.player;
			const playerState = player.getPlayerState();
			if (Number.isFinite(state.currentTime)
					&& (!currentPlayer.synced
						|| Math.abs(player.getCurrentTime() - state.currentTime) > SYNC_TOLERANCE_SECONDS)) {
				youtubeTime = state.currentTime;
				player.seekTo(state.currentTime, true);
				currentPlayer.synced = true;
			}
			if (state.muted) player.mute();
			else player.unMute();
			if (state.playing && playerState !== window.YT.PlayerState.PLAYING) player.playVideo();
			if (!state.playing && playerState === window.YT.PlayerState.PLAYING) player.pauseVideo();
			scheduleAutoplayCheck(state);
		}
	}

	function applySnapshot(state, host) {
		const previousUrl = currentIndex >= 0 ? queue[currentIndex]?.url : null;
		queue.splice(0, queue.length, ...state.queue);
		currentIndex = state.currentIndex;
		isHost = host;
		lastPartyState = state;
		const selected = currentIndex >= 0 ? queue[currentIndex] : null;
		if (!selected) {
			currentPlayer = null;
			showEmptyPlayer();
		} else {
			if (selected.url !== previousUrl || !currentPlayer) showPlayer(selected, state);
			syncPlayer(state);
		}
		participantCount.textContent = `${state.participantCount} ${state.participantCount === 1 ? 'person' : 'people'} connected`;
		partyNote.textContent = isHost
			? 'Share the invite link with people on your Wi-Fi. You control playback; everyone can add videos.'
			: 'You joined the host’s watch party. Playback is controlled by the host; you can add videos.';
		document.querySelector('.host-pill').innerHTML = `<span class="live-dot"></span> ${isHost ? 'HOST SESSION' : 'GUEST SESSION'}`;
		document.querySelector('.avatar').textContent = isHost ? 'H' : 'G';
		document.querySelector('.avatar').setAttribute('aria-label', isHost ? 'Host profile' : 'Guest profile');
		document.querySelector('.host-control-label').textContent = isHost ? 'HOST CONTROLS' : 'HOST ONLY';
		playButton.disabled = !selected || selected.type === 'link' || !isHost;
		muteButton.disabled = !selected || selected.type === 'link' || !isHost;
		document.getElementById('previous-video').disabled = !isHost || queue.length === 0;
		document.getElementById('next-video').disabled = !isHost || queue.length === 0;
		clearButton.disabled = !isHost || queue.length === 0;
		renderQueue();
	}

	function renderQueue() {
		list.replaceChildren();
		count.textContent = String(queue.length);
		if (queue.length === 0) {
			const empty = document.createElement('div');
			empty.className = 'queue-empty';
			empty.innerHTML = '<span class="queue-empty-icon" aria-hidden="true">☷</span><strong>Your queue is looking a little quiet</strong><span>Add a video link below and it’ll appear here.</span>';
			list.append(empty);
			return;
		}

		queue.forEach((item, index) => {
			const row = document.createElement('div');
			row.className = `queue-item${index === currentIndex ? ' is-current' : ''}`;
			const number = document.createElement('span');
			number.className = 'queue-item-index';
			number.textContent = index === currentIndex ? '▶' : String(index + 1).padStart(2, '0');
			const info = document.createElement('div');
			info.className = 'queue-item-info';
			info.tabIndex = isHost ? 0 : -1;
			info.setAttribute('role', isHost ? 'button' : 'text');
			info.setAttribute('aria-label', isHost ? `Play ${item.title}` : item.title);
			const title = document.createElement('strong');
			title.textContent = item.title;
			const subtitle = document.createElement('span');
			subtitle.textContent = item.type === 'youtube' ? 'YouTube' : item.type === 'video' ? 'Direct video' : 'External link';
			info.append(title, subtitle);
			if (isHost) {
				info.addEventListener('click', () => selectVideo(index));
				info.addEventListener('keydown', event => {
					if (event.key === 'Enter' || event.key === ' ') {
						event.preventDefault();
						selectVideo(index);
					}
				});
			}
			row.append(number, info);
			if (isHost) {
				const remove = document.createElement('button');
				remove.className = 'remove-button';
				remove.type = 'button';
				remove.textContent = '×';
				remove.setAttribute('aria-label', `Remove ${item.title}`);
				remove.addEventListener('click', () => removeVideo(index));
				row.append(remove);
			}
			list.append(row);
		});
	}

	function selectVideo(index) {
		if (!isHost || index < 0 || index >= queue.length) return;
		send({ action: 'select', index });
	}

	function removeVideo(index) {
		if (isHost) send({ action: 'remove', index });
	}

	function connect() {
		const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
		socket = new WebSocket(`${protocol}//${window.location.host}/ws/watch-party`);
		status.textContent = 'Connecting…';
		socket.addEventListener('open', () => {
			status.textContent = 'Connected';
			status.classList.add('is-connected');
			socket.send(JSON.stringify({ action: 'join', code: partyCode, hostToken }));
		});
		socket.addEventListener('message', event => {
			const message = JSON.parse(event.data);
			if (message.type === 'snapshot') applySnapshot(message.state, message.host);
			if (message.type === 'error') {
				hint.textContent = message.message;
				hint.classList.add('is-error');
			}
		});
		socket.addEventListener('close', () => {
			status.textContent = 'Disconnected — reconnecting…';
			status.classList.remove('is-connected');
			reconnectTimer = window.setTimeout(connect, 2000);
		});
		socket.addEventListener('error', () => {
			status.textContent = 'Connection problem';
			status.classList.remove('is-connected');
		});
	}

	form.addEventListener('submit', event => {
		event.preventDefault();
		const item = parseVideo(input.value.trim());
		if (!item) {
			hint.textContent = 'Enter a valid http or https video link.';
			hint.classList.add('is-error');
			input.focus();
			return;
		}
		send({ action: 'add', video: item });
		input.value = '';
		hint.classList.remove('is-error');
		hint.textContent = isHost ? 'Adding to the shared watch queue…' : 'Suggesting a video to the host…';
	});

	playerFrame.addEventListener('click', event => {
		if (event.target.id === 'focus-link') input.focus();
	});
	document.getElementById('focus-link').addEventListener('click', () => input.focus());
	clearButton.addEventListener('click', () => {
		if (isHost) send({ action: 'clear' });
	});
	document.getElementById('next-video').addEventListener('click', () => {
		if (isHost && queue.length) selectVideo((currentIndex + 1) % queue.length);
	});
	document.getElementById('previous-video').addEventListener('click', () => {
		if (isHost && queue.length) selectVideo((currentIndex - 1 + queue.length) % queue.length);
	});
	playButton.addEventListener('click', () => {
		if (!isHost || !currentPlayer) return;
		const playing = !isPlaying;
		if (currentPlayer.type === 'video') {
			if (playing) currentPlayer.element.play().catch(() => {
				hint.textContent = 'Playback could not start. Check the video URL and try again.';
				hint.classList.add('is-error');
			});
			else currentPlayer.element.pause();
		} else if (currentPlayer.type === 'youtube') {
			if (!currentPlayer.ready) return;
			if (playing) currentPlayer.player.playVideo();
			else currentPlayer.player.pauseVideo();
			setPlaying(playing);
			sendPlayback(true);
		}
	});
	muteButton.addEventListener('click', () => {
		if (!isHost || !currentPlayer) return;
		isMuted = !isMuted;
		if (currentPlayer.type === 'video') currentPlayer.element.muted = isMuted;
		else if (currentPlayer.type === 'youtube' && currentPlayer.ready) {
			if (isMuted) currentPlayer.player.mute();
			else currentPlayer.player.unMute();
		}
		muteButton.textContent = isMuted ? '◌' : '◖';
		sendPlayback(true);
	});

	document.getElementById('copy-code').addEventListener('click', async event => {
		const button = event.currentTarget;
		const label = document.getElementById('copy-label');
		const inviteUrl = `${inviteOrigin}/?party=${encodeURIComponent(partyCode)}`;
		try {
			await navigator.clipboard.writeText(inviteUrl);
		} catch {
			const temporaryInput = document.createElement('textarea');
			temporaryInput.value = inviteUrl;
			temporaryInput.style.position = 'fixed';
			temporaryInput.style.opacity = '0';
			document.body.append(temporaryInput);
			temporaryInput.select();
			const copied = document.execCommand('copy');
			temporaryInput.remove();
			if (!copied) {
				label.textContent = 'Copy unavailable';
				return;
			}
		}
		label.textContent = 'Copied!';
		button.setAttribute('aria-label', 'Invite link copied');
		window.setTimeout(() => {
			label.textContent = 'Copy invite';
			button.setAttribute('aria-label', 'Copy invite');
		}, 1800);
	});

	window.setInterval(() => {
		if (isHost && currentPlayer?.type === 'youtube' && currentPlayer.ready) {
			youtubeTime = currentPlayer.player.getCurrentTime() || 0;
			if (currentPlayer.player.getPlayerState() === window.YT.PlayerState.PLAYING) {
				setPlaying(true);
				sendPlayback();
			}
		}
	}, PLAYBACK_UPDATE_INTERVAL_MS);
	window.addEventListener('beforeunload', () => window.clearTimeout(reconnectTimer));
	connect();
})();
