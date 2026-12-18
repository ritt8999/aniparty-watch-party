package com.aniparty;

import java.util.List;

public record PartySnapshot(
		List<VideoItem> queue,
		int currentIndex,
		boolean playing,
		double currentTime,
		boolean muted,
		int participantCount) {
}
