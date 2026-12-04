package dev.cubism.client.mixin.render;

import dev.cubism.end.OrbitalCrystal;
import net.minecraft.client.renderer.entity.state.EndCrystalRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(EndCrystalRenderState.class)
public abstract class EndCrystalRenderStateMixin implements OrbitalCrystal {
	@Unique private int cubism$slot = -1;

	@Override
	public int cubism$orbitalSlot() {
		return this.cubism$slot;
	}

	@Override
	public void cubism$orbitalSlot(int slot) {
		this.cubism$slot = slot;
	}
}
