package dev.cubism.client.gui;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;

import java.awt.Color;
import java.util.Locale;
import java.util.function.IntConsumer;

final class PlanetColorPickerScreen extends Screen {
	private static final int SIZE = 128;
	private static final Identifier WHEEL = Identifier.fromNamespaceAndPath("celestial_cubism", "workshop/color_wheel");
	private final PlanetEditorScreen back;
	private final IntConsumer apply;
	private float hue;
	private float saturation;
	private float brightness;
	private boolean textureRegistered;
	private int left;
	private int top;

	PlanetColorPickerScreen(PlanetEditorScreen back, String field, int color, IntConsumer apply) {
		super(Component.literal(field));
		this.back = back;
		this.apply = apply;
		float[] hsb = Color.RGBtoHSB(color >> 16 & 255, color >> 8 & 255, color & 255, null);
		this.hue = hsb[0];
		this.saturation = hsb[1];
		this.brightness = hsb[2];
	}

	@Override
	protected void init() {
		this.left = this.width / 2 - 64;
		this.top = Math.max(20, this.height / 2 - 98);
		if (!this.textureRegistered) {
			this.minecraft.getTextureManager().register(WHEEL, createWheel());
			this.textureRegistered = true;
		}
		this.addRenderableWidget(new Wheel());
		var slider = new AbstractSliderButton(left, top + SIZE + 3, SIZE, 20, Component.empty(), brightness) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.literal("Brightness " + Math.round(this.value * 100.0) + "%"));
			}

			@Override
			protected void applyValue() {
				brightness = (float) this.value;
			}
		};
		slider.updateMessage();
		this.addRenderableWidget(slider);
		this.addRenderableWidget(Button.builder(Component.literal("Cancel"), button -> this.onClose())
			.bounds(left - 2, top + SIZE + 52, 64, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Use color"), button -> {
			this.apply.accept(this.color() & 0xFFFFFF);
			this.onClose();
		}).bounds(left + 66, top + SIZE + 52, 64, 20).build());
	}

	private static DynamicTexture createWheel() {
		var image = new NativeImage(SIZE, SIZE, true);
		for (int y = 0; y < SIZE; y++) {
			for (int x = 0; x < SIZE; x++) {
				double dx = x + 0.5 - SIZE / 2.0;
				double dy = y + 0.5 - SIZE / 2.0;
				double radius = Math.hypot(dx, dy);
				if (radius <= SIZE / 2.0) {
					int color = Color.HSBtoRGB(angle(dx, dy), (float) (radius / (SIZE / 2.0)), 1.0F);
					image.setPixel(x, y, color);
				}
			}
		}
		return new DynamicTexture(() -> "Planet Workshop color wheel", image);
	}

	private static float angle(double x, double y) {
		double turns = Math.atan2(y, x) / (2.0 * Math.PI);
		return (float) (turns < 0.0 ? turns + 1.0 : turns);
	}

	private int color() {
		return Color.HSBtoRGB(hue, saturation, brightness);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		graphics.centeredText(this.font, this.title, this.width / 2, top - 14, 0xFFFFF3BE);
		int y = top + SIZE + 29;
		graphics.fill(left, y, left + SIZE, y + 17, this.color());
		String hex = String.format(Locale.ROOT, "#%06X", this.color() & 0xFFFFFF);
		int textColor = this.brightness >= 0.7F && this.saturation < 0.62F ? 0xFF121622 : 0xFFFFFFFF;
		graphics.centeredText(this.font, hex, this.width / 2, y + 5, textColor);
	}

	@Override
	public void removed() {
		if (this.textureRegistered) {
			this.minecraft.getTextureManager().release(WHEEL);
			this.textureRegistered = false;
		}
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(this.back);
	}

	private final class Wheel extends AbstractWidget {
		private Wheel() {
			super(left, top, SIZE, SIZE, Component.literal("Hue and saturation"));
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			this.select(event.x(), event.y());
		}

		@Override
		protected void onDrag(MouseButtonEvent event, double deltaX, double deltaY) {
			this.select(event.x(), event.y());
		}

		private void select(double x, double y) {
			double dx = x - (this.getX() + SIZE / 2.0);
			double dy = y - (this.getY() + SIZE / 2.0);
			hue = angle(dx, dy);
			saturation = (float) Math.min(1.0, Math.hypot(dx, dy) / (SIZE / 2.0));
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
			graphics.blit(RenderPipelines.GUI_TEXTURED, WHEEL, this.getX(), this.getY(), 0.0F, 0.0F, SIZE, SIZE, SIZE, SIZE);
			double angle = 2.0 * Math.PI * hue;
			int x = this.getX() + SIZE / 2 + (int) Math.round(Math.cos(angle) * saturation * (SIZE / 2.0 - 3.0));
			int y = this.getY() + SIZE / 2 + (int) Math.round(Math.sin(angle) * saturation * (SIZE / 2.0 - 3.0));
			graphics.fill(x - 3, y - 3, x + 4, y + 4, 0xFF111111);
			graphics.fill(x - 2, y - 2, x + 3, y + 3, 0xFFFFFFFF);
			graphics.fill(x - 1, y - 1, x + 2, y + 2, color());
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			this.defaultButtonNarrationText(output);
		}
	}
}
