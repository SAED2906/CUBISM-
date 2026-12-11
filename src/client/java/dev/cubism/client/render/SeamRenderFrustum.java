package dev.cubism.client.render;

import dev.cubism.seam.SeamInteraction;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;

/** Tests a storage bounding box against the frustum in the camera's face. */
public final class SeamRenderFrustum extends Frustum {
	private final Frustum source;
	private final int[] motion;

	public SeamRenderFrustum(Frustum source, int[] motion) {
		super(source);
		this.source = source;
		this.motion = motion;
	}

	@Override
	public boolean isVisible(AABB box) {
		return box.isInfinite() || this.source.isVisible(new AABB(
			SeamInteraction.move(this.motion, box.getMinPosition()), SeamInteraction.move(this.motion, box.getMaxPosition())));
	}
}
