package dev.cubism.client.mixin.render;
import dev.cubism.client.render.EndDragonRoll;

import net.minecraft.client.renderer.entity.state.EnderDragonRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(EnderDragonRenderState.class)
public abstract class EnderDragonRenderStateMixin implements EndDragonRoll {
	@Unique private float cubism$roll;

	@Override
	public float cubism$getRoll() {
		return this.cubism$roll;
	}

	@Override
	public void cubism$setRoll(float roll) {
		this.cubism$roll = roll;
	}
}
