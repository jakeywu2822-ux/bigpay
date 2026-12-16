package com.bigpay;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;

public class BigPayClient implements ClientModInitializer {
	/** 10,000,000.00 and up -> top-of-screen alert. */
	static final BigDecimal ALERT_MIN = new BigDecimal("10000000");
	/** 100,000,000.00 and up -> massive fireworks cutscene. */
	static final BigDecimal MEGA_MIN = new BigDecimal("100000000");

	// "<name> paid you $10,000,000.00"  (also understands 10M / 2.5B style suffixes)
	private static final Pattern PAID = Pattern.compile(
		"(\\S+)\\s+paid you\\s+\\$?([\\d,]+(?:\\.\\d+)?)(?:([kmbt])(?![a-z]))?",
		Pattern.CASE_INSENSITIVE);

	@Override
	public void onInitializeClient() {
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay) {
				handle(message.getString());
			}
		});
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("bigpay", "overlay"), Overlay::render);
	}

	private static void handle(String text) {
		Matcher m = PAID.matcher(text);
		if (!m.find()) {
			return;
		}

		BigDecimal amount;
		try {
			amount = new BigDecimal(m.group(2).replace(",", ""));
		} catch (NumberFormatException e) {
			return;
		}
		String suffix = m.group(3);
		if (suffix != null) {
			switch (suffix.toLowerCase()) {
				case "k" -> amount = amount.multiply(new BigDecimal("1000"));
				case "m" -> amount = amount.multiply(new BigDecimal("1000000"));
				case "b" -> amount = amount.multiply(new BigDecimal("1000000000"));
				case "t" -> amount = amount.multiply(new BigDecimal("1000000000000"));
				default -> { }
			}
		}

		if (amount.compareTo(ALERT_MIN) < 0) {
			return;
		}

		String name = m.group(1).replaceAll("[^A-Za-z0-9_.]", "");
		if (name.isEmpty()) {
			name = "Someone";
		}

		Overlay.push(new Overlay.Payment(name, amount, amount.compareTo(MEGA_MIN) >= 0));
	}
}
