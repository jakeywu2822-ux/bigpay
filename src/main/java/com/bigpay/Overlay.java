package com.bigpay;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/** Draws the payment alert banner and the full-screen fireworks cutscene. */
final class Overlay {
	record Payment(String name, BigDecimal amount, boolean mega) {}

	private static final class Rocket {
		float x, y, vy, targetY;
		int rgb;
	}

	private static final class Spark {
		float x, y, vx, vy, age, life, size;
		int rgb;
	}

	private static final long ALERT_MS = 5000;
	private static final long MEGA_MS = 10000;

	private static final int[] PALETTE = {
		0xFF3B30, 0xFFD60A, 0x34C759, 0x32ADE6, 0xBF5AF2, 0xFF9F0A, 0xFFFFFF, 0xFF2D95, 0x00FFD5
	};

	private static final DecimalFormat MONEY =
		new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
	private static final Random RNG = new Random();

	private static final Deque<Payment> QUEUE = new ArrayDeque<>();
	private static final List<Rocket> ROCKETS = new ArrayList<>();
	private static final List<Spark> SPARKS = new ArrayList<>();

	private static Payment current;
	private static long start, lastFrame, nextLaunch, lastBlast, lastLaunchSound;
	private static boolean finale1, finale2;

	private Overlay() {}

	static void push(Payment p) {
		if (QUEUE.size() < 8) {
			QUEUE.add(p);
		}
	}

	// ------------------------------------------------------------------ frame

	static void render(GuiGraphicsExtractor g, DeltaTracker tracker) {
		long now = System.currentTimeMillis();

		if (current != null && now - start > (current.mega() ? MEGA_MS : ALERT_MS)) {
			current = null;
			ROCKETS.clear();
			SPARKS.clear();
		}
		if (current == null) {
			current = QUEUE.poll();
			if (current == null) {
				return;
			}
			start = now;
			lastFrame = now;
			nextLaunch = now + 500;
			finale1 = false;
			finale2 = false;
			if (current.mega()) {
				sound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
				sound(SoundEvents.PLAYER_LEVELUP, 0.8f, 1.0f);
			} else {
				sound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.2f, 0.9f);
			}
		}

		Minecraft mc = Minecraft.getInstance();
		int w = mc.getWindow().getGuiScaledWidth();
		int h = mc.getWindow().getGuiScaledHeight();
		long el = now - start;

		if (current.mega()) {
			renderMega(g, mc.font, w, h, el, now);
		} else {
			renderAlert(g, mc.font, w, el);
		}
		lastFrame = now;
	}

	// ------------------------------------------------------------------ alert banner (10M+)

	private static void renderAlert(GuiGraphicsExtractor g, Font font, int w, long el) {
		Component title = Component.literal("PAYMENT RECEIVED").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
		Component line = Component.literal(current.name()).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD)
			.append(Component.literal(" paid you ").withStyle(ChatFormatting.WHITE))
			.append(Component.literal("$" + MONEY.format(current.amount())).withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));

		int bw = Math.max(font.width(title), font.width(line)) + 44;
		int bh = 38;
		int x = (w - bw) / 2;

		float in = clamp(el / 400f);
		float out = clamp((ALERT_MS - el) / 400f);
		float slide = Math.min(easeOutCubic(in), easeOutCubic(out));
		int y = (int) (-bh - 6 + (8 + bh + 6) * slide);

		g.fill(x - 2, y - 2, x + bw + 2, y + bh + 2, 0xFFFFAA00);
		g.fill(x, y, x + bw, y + bh, 0xF0101018);
		g.fill(x, y, x + 5, y + bh, 0xFFFFAA00);
		// progress bar along the bottom
		float left = clamp(1f - el / (float) ALERT_MS);
		g.fill(x + 5, y + bh - 3, x + 5 + (int) ((bw - 5) * left), y + bh, 0xFF55FF55);

		g.text(font, title, x + 16, y + 7, 0xFFFFFFFF, true);
		g.text(font, line, x + 16, y + 21, 0xFFFFFFFF, true);
	}

	// ------------------------------------------------------------------ cutscene (100M+)

	private static void renderMega(GuiGraphicsExtractor g, Font font, int w, int h, long el, long now) {
		float t = el / 1000f;
		float total = MEGA_MS / 1000f;
		float env = Math.min(clamp(t / 0.5f), clamp((total - 0.25f - t) / 0.9f));
		float dt = Math.min(0.05f, Math.max(0f, (now - lastFrame) / 1000f));

		// ---- simulate
		if (el > 400 && el < 7000 && now >= nextLaunch) {
			int n = RNG.nextInt(4) == 0 ? 3 : 1;
			for (int i = 0; i < n; i++) {
				launch(w, h, now);
			}
			nextLaunch = now + 160 + RNG.nextInt(260);
		}
		if (!finale1 && el >= 3400) {
			finale1 = true;
			finale(w, h, now);
		}
		if (!finale2 && el >= 6200) {
			finale2 = true;
			finale(w, h, now);
		}
		updateRockets(h, dt, now);
		updateSparks(h, dt);

		// ---- draw
		var pose = g.pose();
		pose.pushMatrix();
		if (t < 1.0f) {
			float s = (1.0f - t) * 6f;
			pose.translate((RNG.nextFloat() - 0.5f) * s, (RNG.nextFloat() - 0.5f) * s);
		}

		g.fill(0, 0, w, h, argb(env * 0.65f, 0x02020C));

		for (Spark s : SPARKS) {
			float life = clamp(1f - s.age / s.life);
			float a = life * life * Math.min(1f, env + 0.4f);
			int sz = Math.max(1, Math.round(s.size * (0.5f + 0.5f * life)));
			int x = (int) s.x;
			int y = (int) s.y;
			g.fill(x, y, x + sz, y + sz, argb(a, s.rgb));
			int tx = (int) (s.x - s.vx * 0.03f);
			int ty = (int) (s.y - s.vy * 0.03f);
			g.fill(tx, ty, tx + Math.max(1, sz - 1), ty + Math.max(1, sz - 1), argb(a * 0.5f, s.rgb));
		}
		for (Rocket r : ROCKETS) {
			g.fill((int) r.x - 1, (int) r.y, (int) r.x + 2, (int) r.y + 6, 0xFFFFE9A8);
		}

		// letterbox bars
		int bar = (int) (h * 0.13f * easeOutCubic(clamp(t / 0.6f)));
		g.fill(0, 0, w, bar, argb(env, 0x000000));
		g.fill(0, h - bar, w, h, argb(env, 0x000000));

		// golden flash at the start
		if (t < 0.6f) {
			g.fill(0, 0, w, h, argb((1f - t / 0.6f) * 0.85f, 0xFFD34D));
		}

		if (env > 0.03f) {
			int hue = (int) ((now / 6) % 360);
			Component title = Component.literal("MEGA PAYMENT!").withStyle(ChatFormatting.BOLD);
			if (t > 0.35f) {
				float p = clamp((t - 0.35f) / 0.7f);
				drawScaled(g, font, title, w / 2f, h * 0.27f, fit(font, title, w, 6f) * easeOutBack(p), argb(env, hsv(hue)));
			}

			Component name = Component.literal(current.name()).withStyle(ChatFormatting.BOLD);
			if (t > 0.9f) {
				float p = clamp((t - 0.9f) / 0.5f);
				drawScaled(g, font, name, w / 2f, h * 0.42f, fit(font, name, w, 4f) * easeOutBack(p), argb(env, 0xFFFF55));
			}

			Component paid = Component.literal("paid you");
			if (t > 1.3f) {
				drawScaled(g, font, paid, w / 2f, h * 0.51f, 2f * easeOutCubic(clamp((t - 1.3f) / 0.4f)), argb(env, 0xDDDDDD));
			}

			if (t > 1.6f) {
				float p = clamp((t - 1.6f) / 1.8f);
				double shown = current.amount().doubleValue() * easeOutCubic(p);
				Component amt = Component.literal("$" + MONEY.format(shown)).withStyle(ChatFormatting.BOLD);
				float pulse = p >= 1f ? 1f + 0.04f * (float) Math.sin(t * 8f) : 1f;
				Component widest = Component.literal("$" + MONEY.format(current.amount())).withStyle(ChatFormatting.BOLD);
				drawScaled(g, font, amt, w / 2f, h * 0.63f, fit(font, widest, w, 4f) * pulse, argb(env, 0x55FF55));
			}
		}

		pose.popMatrix();
	}

	private static void launch(int w, int h, long now) {
		Rocket r = new Rocket();
		r.x = w * (0.1f + 0.8f * RNG.nextFloat());
		r.y = h;
		r.vy = -h * (0.8f + 0.4f * RNG.nextFloat());
		r.targetY = h * (0.12f + 0.38f * RNG.nextFloat());
		r.rgb = PALETTE[RNG.nextInt(PALETTE.length)];
		ROCKETS.add(r);
		if (now - lastLaunchSound > 120) {
			lastLaunchSound = now;
			sound(SoundEvents.FIREWORK_ROCKET_LAUNCH, 0.9f + RNG.nextFloat() * 0.3f, 0.5f);
		}
	}

	private static void finale(int w, int h, long now) {
		for (int i = 0; i < 7; i++) {
			burst(w * (0.08f + 0.84f * i / 6f), h * (0.15f + 0.3f * RNG.nextFloat()), h, 170, now);
		}
	}

	private static void updateRockets(int h, float dt, long now) {
		for (int i = ROCKETS.size() - 1; i >= 0; i--) {
			Rocket r = ROCKETS.get(i);
			r.y += r.vy * dt;
			if (SPARKS.size() < 2500) {
				Spark s = new Spark();
				s.x = r.x;
				s.y = r.y + 6;
				s.vx = (RNG.nextFloat() - 0.5f) * 20f;
				s.vy = 20f + RNG.nextFloat() * 30f;
				s.life = 0.35f;
				s.size = 2;
				s.rgb = 0xFFB347;
				SPARKS.add(s);
			}
			if (r.y <= r.targetY) {
				ROCKETS.remove(i);
				burst(r.x, r.y, h, 90 + RNG.nextInt(70), now);
			}
		}
	}

	private static void burst(float x, float y, int h, int count, long now) {
		int c1 = PALETTE[RNG.nextInt(PALETTE.length)];
		int c2 = PALETTE[RNG.nextInt(PALETTE.length)];
		boolean ring = RNG.nextInt(3) == 0;
		float base = h * (0.28f + 0.22f * RNG.nextFloat());
		for (int i = 0; i < count && SPARKS.size() < 2500; i++) {
			float ang = RNG.nextFloat() * (float) (Math.PI * 2);
			float spd = ring ? base : base * (0.25f + 0.75f * (float) Math.sqrt(RNG.nextFloat()));
			Spark s = new Spark();
			s.x = x;
			s.y = y;
			s.vx = (float) Math.cos(ang) * spd;
			s.vy = (float) Math.sin(ang) * spd;
			s.life = 1.1f + RNG.nextFloat() * 1.0f;
			s.size = RNG.nextInt(4) == 0 ? 3 : 2;
			s.rgb = RNG.nextInt(3) == 0 ? c2 : c1;
			SPARKS.add(s);
		}
		if (now - lastBlast > 80) {
			lastBlast = now;
			sound(SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 0.8f + RNG.nextFloat() * 0.4f, 0.7f);
			if (RNG.nextInt(2) == 0) {
				sound(SoundEvents.FIREWORK_ROCKET_TWINKLE, 0.9f + RNG.nextFloat() * 0.3f, 0.6f);
			}
		}
	}

	private static void updateSparks(int h, float dt) {
		float gravity = h * 0.22f;
		float drag = (float) Math.pow(0.985, dt * 60.0);
		for (int i = SPARKS.size() - 1; i >= 0; i--) {
			Spark s = SPARKS.get(i);
			s.age += dt;
			if (s.age >= s.life) {
				SPARKS.remove(i);
				continue;
			}
			s.vx *= drag;
			s.vy = s.vy * drag + gravity * dt;
			s.x += s.vx * dt;
			s.y += s.vy * dt;
		}
	}

	// ------------------------------------------------------------------ helpers

	private static void drawScaled(GuiGraphicsExtractor g, Font font, Component text, float cx, float cy, float scale, int color) {
		if (scale <= 0.01f) {
			return;
		}
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(cx, cy);
		pose.scale(scale, scale);
		g.text(font, text, -font.width(text) / 2, -font.lineHeight / 2, color, true);
		pose.popMatrix();
	}

	/** Largest scale (up to max) at which the text still fits in 85% of the screen width. */
	private static float fit(Font font, Component text, int w, float max) {
		return Math.min(max, (w * 0.85f) / Math.max(1, font.width(text)));
	}

	private static void sound(SoundEvent ev, float pitch, float volume) {
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(ev, pitch, volume));
	}

	private static float clamp(float v) {
		return v < 0f ? 0f : Math.min(v, 1f);
	}

	private static float easeOutCubic(float x) {
		float p = 1f - x;
		return 1f - p * p * p;
	}

	private static float easeOutBack(float x) {
		float c1 = 1.70158f;
		float c3 = c1 + 1f;
		float p = x - 1f;
		return 1f + c3 * p * p * p + c1 * p * p;
	}

	private static int argb(float alpha, int rgb) {
		int a = (int) (clamp(alpha) * 255f);
		return (a << 24) | (rgb & 0xFFFFFF);
	}

	private static int hsv(int hueDeg) {
		float hh = (hueDeg % 360) / 60f;
		int i = (int) hh;
		float f = hh - i;
		float q = 1f - f;
		float r, gg, b;
		switch (i) {
			case 0 -> { r = 1; gg = f; b = 0; }
			case 1 -> { r = q; gg = 1; b = 0; }
			case 2 -> { r = 0; gg = 1; b = f; }
			case 3 -> { r = 0; gg = q; b = 1; }
			case 4 -> { r = f; gg = 0; b = 1; }
			default -> { r = 1; gg = 0; b = q; }
		}
		return ((int) (r * 255) << 16) | ((int) (gg * 255) << 8) | (int) (b * 255);
	}
}
