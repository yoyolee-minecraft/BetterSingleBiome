package com.yoyolee.bettersinglebiome.client.screen;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** Slider over [min, max] that cannot cross a partner value (a minimum stays below its maximum). */
public class RangeSlider extends AbstractSliderButton {
	private final float min;
	private final float max;
	private final Component prefix;
	private final DoubleSupplier lowerLimit;
	private final DoubleSupplier upperLimit;
	private final DoubleConsumer setter;

	public RangeSlider(
		final int width, final Component prefix, final float min, final float max, final float value,
		final DoubleSupplier lowerLimit, final DoubleSupplier upperLimit, final DoubleConsumer setter
	) {
		super(0, 0, width, 20, Component.empty(), (Mth.clamp(value, min, max) - min) / (max - min));
		this.min = min;
		this.max = max;
		this.prefix = prefix;
		this.lowerLimit = lowerLimit;
		this.upperLimit = upperLimit;
		this.setter = setter;
		this.updateMessage();
	}

	protected float currentValue() {
		return this.current();
	}

	private float current() {
		float raw = this.min + (float) this.value * (this.max - this.min);
		return this.max - this.min > 50.0F ? Math.round(raw) : Math.round(raw * 100.0F) / 100.0F;
	}

	@Override
	protected void updateMessage() {
		this.setMessage(Component.empty().append(this.prefix).append(String.format(java.util.Locale.ROOT, " %.2f", this.current())));
	}

	@Override
	protected void applyValue() {
		float clamped = (float) Mth.clamp(this.current(), this.lowerLimit.getAsDouble(), this.upperLimit.getAsDouble());
		if (clamped != this.current()) {
			this.value = (clamped - this.min) / (this.max - this.min);
			this.updateMessage();
		}
		this.setter.accept(this.current());
	}
}
