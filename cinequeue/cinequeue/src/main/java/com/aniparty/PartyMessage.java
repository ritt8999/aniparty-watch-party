package com.aniparty;

public record PartyMessage(
		String action,
		String code,
		String hostToken,
		VideoItem video,
		Integer index,
		Boolean playing,
		Double currentTime,
		Boolean muted) {
}
