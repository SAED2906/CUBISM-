package dev.cubism.client;

import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamInteraction;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Keeps the pose and rolling sound of a cart moving over the gap between faces. */
public final class CrossingCarts {
	private static final Map<AbstractMinecart, Easing> EASING = new WeakHashMap<>();
	private static final int MAX_TICKS = 200;
	private static final int MAX_COAST = 2;

	private CrossingCarts() {}

	public static boolean overGap(AbstractMinecart cart) {
		Easing easing = EASING.get(cart);
		return easing != null && !easing.onRail && cart.tickCount - easing.since <= MAX_TICKS;
	}

	private static final class Easing {
		private final int since;
		private float yRot = Float.NaN;
		private float xRot;
		private Vec3 step = Vec3.ZERO;
		private int coasted;
		private Vec3 beforeCoast = Vec3.ZERO;
		/** The cart went back to where it stopped, and coasts again only after an update of the server. */
		private boolean stopped;
		private boolean onRail;
		/** The unit way that the pose points along, or null before the first. */
		private @Nullable Vec3 way;

		private Easing(int since) {
			this.since = since;
		}

		/** Vanilla points a cart on a rail the same, by its unit way. */
		private void point(Vec3 way) {
			this.way = way;
			this.yRot = (float) Math.toDegrees(Math.atan2(way.z, way.x));
			// Vanilla takes atan(y) * 73, which is close to the true angle up to the 45 degrees of a rail and stops at 57.
			// Over the curve the way gets upright, and a cart there lay 33 degrees off the face it was on.
			this.xRot = (float) Math.toDegrees(Math.asin(Mth.clamp(way.y, -1.0, 1.0)));
		}
	}

	/** Starts the pose of a crossing cart along {@code way}, the rail it left turned into the new region, if known. */
	public static void easing(AbstractMinecart cart, @Nullable Vec3 way) {
		Easing easing = new Easing(cart.tickCount);
		way = way == null ? null : acrossEdge(cart, way);
		if (way != null && way.lengthSqr() >= 1.0E-6) {
			easing.point(way.normalize());
		}
		EASING.put(cart, easing);
	}

	/**
	 * Runs after the interpolation of a tick. The crossing reaches the client between two updates of the server, so
	 * the cart eased to it and then stood still until the next update, and it stood still again when the server lagged.
	 * A crossing cart without a move moves on by its last step. If no update comes, it goes back to where it stopped:
	 * the server sends nothing for a cart that stands still.
	 */
	public static void coast(AbstractMinecart cart) {
		Easing easing = EASING.get(cart);
		if (easing == null) {
			return;
		}
		if (cart.tickCount - easing.since > MAX_TICKS) {
			EASING.remove(cart);
			return;
		}
		Vec3 target = new Vec3(cart.lerpTargetX(), cart.lerpTargetY(), cart.lerpTargetZ());
		boolean interpolating = target.distanceToSqr(cart.position()) > 1.0E-8;
		if (easing.stopped) {
			if (!interpolating || target.equals(easing.beforeCoast)) {
				return;
			}
			easing.stopped = false;
		}
		Vec3 moved = cart.position().subtract(new Vec3(cart.xo, cart.yo, cart.zo));
		if (moved.lengthSqr() >= 1.0E-6 && easing.coasted == 0) {
			easing.step = moved;
		} else if (interpolating) {
			// An update came while the cart coasted.
			easing.coasted = 0;
		} else if (easing.coasted < MAX_COAST && easing.step.lengthSqr() >= 1.0E-6) {
			if (easing.coasted++ == 0) {
				easing.beforeCoast = cart.position();
			}
			cart.setPos(cart.position().add(easing.step));
		} else if (easing.coasted == MAX_COAST) {
			easing.coasted = 0;
			easing.step = Vec3.ZERO;
			easing.stopped = true;
			cart.lerpTo(easing.beforeCoast.x, easing.beforeCoast.y, easing.beforeCoast.z, cart.getYRot(), cart.getXRot(), 1);
		}
	}

	/**
	 * The way of a cart over the curve of an edge: straight across the edge and along the curve, to the side the cart
	 * goes. A pose has a yaw and a pitch but no roll, so it lies on the curve only while it points straight across the
	 * edge. A cart that came off a corner rail at the edge also went along the edge, and it was drawn on its side. The
	 * server also moves the cart steeper than the curve there, and a pose along that move stood the cart on its end.
	 */
	private static Vec3 acrossEdge(AbstractMinecart cart, Vec3 way) {
		SeamLayout layout = SeamLayout.of(cart);
		Vec3 middle = cart.getBoundingBox().getCenter();
		int region = layout == null ? -1 : SeamInteraction.regionFace(layout, middle.x, middle.z);
		Vec3 gravity = region < 0 || region == SeamLayout.SPACE ? null : layout.gravity.airGravity(middle.x, middle.y, middle.z, layout.edgeRounding());
		Vec3 along = gravity == null ? Vec3.ZERO : gravity.cross(new Vec3(0.0, 1.0, 0.0));
		if (along.lengthSqr() < 1.0E-4) {
			return way;
		}
		Vec3 across = along.cross(gravity).normalize();
		double side = way.dot(across);
		if (Math.abs(side) < 1.0E-4) {
			return way;
		}
		across = across.scale(Math.signum(side));
		// Past the diagonal the curve stands upright in this region, and a yaw from a way straight up or down is noise:
		// the cart turned along the edge, onto its side. It leans the way the curve comes from, down the way gravity pulls.
		Vec3 lean = new Vec3(gravity.x, 0.0, gravity.z).normalize().scale(-Math.signum(across.y));
		return across.add(lean.scale(1.0E-3));
	}

	public static void updatePose(AbstractMinecart cart, boolean onRail) {
		Easing easing = EASING.get(cart);
		if (easing == null) {
			return;
		}
		easing.onRail |= onRail;
		if (easing.onRail || cart.tickCount - easing.since > MAX_TICKS) {
			return;
		}
		Vec3 way = acrossEdge(cart, cart.position().subtract(new Vec3(cart.xOld, cart.yOld, cart.zOld)));
		if (way.lengthSqr() >= 1.0E-6) {
			way = way.normalize();
			if (easing.way != null && way.dot(easing.way) < 0.0) {
				way = way.scale(-1.0);
			}
			easing.point(way);
		}
	}

	public static float yaw(AbstractMinecart cart, float vanilla) {
		Easing easing = EASING.get(cart);
		return overGap(cart) && !Float.isNaN(easing.yRot) ? easing.yRot : vanilla;
	}

	public static float pitch(AbstractMinecart cart, float vanilla) {
		Easing easing = EASING.get(cart);
		return overGap(cart) && !Float.isNaN(easing.yRot) ? easing.xRot : vanilla;
	}
}
