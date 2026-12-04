package dev.cubism.mixin.end;

import com.mojang.math.Transformation;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.class)
public interface DisplayAccess {
	@Invoker("setTransformation")
	void cubism$transform(Transformation transformation);

	@Invoker("setPosRotInterpolationDuration")
	void cubism$movementInterpolation(int ticks);

	@Invoker("setWidth")
	void cubism$width(float width);

	@Invoker("setHeight")
	void cubism$height(float height);

	@Invoker("setViewRange")
	void cubism$viewRange(float distance);
}
