package com.aniparty;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class HomeController {

	private static final Logger LOGGER = LoggerFactory.getLogger(HomeController.class);
	private static final String ROOM_CODE_ATTRIBUTE = "aniparty.roomCode";
	private static final String HOST_TOKEN_ATTRIBUTE = "aniparty.hostToken";

	private final WatchPartyService watchPartyService;

	public HomeController(WatchPartyService watchPartyService) {
		this.watchPartyService = watchPartyService;
	}

	@GetMapping("/")
	public String home(@RequestParam(name = "party", required = false) String inviteCode,
			HttpSession session, HttpServletRequest request, Model model) {
		boolean host = inviteCode == null || inviteCode.isBlank();
		String partyCode;
		String hostToken = "";
		if (host) {
			String sessionCode = (String) session.getAttribute(ROOM_CODE_ATTRIBUTE);
			String sessionToken = (String) session.getAttribute(HOST_TOKEN_ATTRIBUTE);
			WatchPartyService.HostRoom room = watchPartyService.getOrCreateHostRoom(sessionCode, sessionToken);
			partyCode = room.code();
			hostToken = room.hostToken();
			session.setAttribute(ROOM_CODE_ATTRIBUTE, partyCode);
			session.setAttribute(HOST_TOKEN_ATTRIBUTE, hostToken);
		} else {
			partyCode = inviteCode.trim().toUpperCase(Locale.ROOT);
		}

		model.addAttribute("partyCode", partyCode);
		model.addAttribute("host", host);
		model.addAttribute("hostToken", hostToken);
		model.addAttribute("inviteOrigin", resolveInviteOrigin(request));
		return "index";
	}

	private String resolveInviteOrigin(HttpServletRequest request) {
		String host = request.getLocalAddr();
		try {
			InetAddress localAddress = InetAddress.getByName(host);
			if (localAddress.isLoopbackAddress() || localAddress.isAnyLocalAddress()) {
				host = findLanAddress().orElse(request.getServerName());
			}
		} catch (UnknownHostException | SocketException exception) {
			LOGGER.warn("Could not determine the LAN address for party invites.", exception);
			host = request.getServerName();
		}

		if (host.contains(":") && !host.startsWith("[")) {
			host = "[" + host + "]";
		}
		int port = request.getServerPort();
		boolean defaultPort = ("http".equalsIgnoreCase(request.getScheme()) && port == 80)
				|| ("https".equalsIgnoreCase(request.getScheme()) && port == 443);
		return request.getScheme() + "://" + host + (defaultPort ? "" : ":" + port);
	}

	private java.util.Optional<String> findLanAddress() throws SocketException {
		Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
		if (interfaces == null) {
			return java.util.Optional.empty();
		}
		for (NetworkInterface networkInterface : Collections.list(interfaces)) {
			if (!networkInterface.isUp() || networkInterface.isLoopback()) {
				continue;
			}
			for (InetAddress address : Collections.list(networkInterface.getInetAddresses())) {
				if (address instanceof Inet4Address && address.isSiteLocalAddress() && !address.isLoopbackAddress()) {
					return java.util.Optional.of(address.getHostAddress());
				}
			}
		}
		return java.util.Optional.empty();
	}
}
