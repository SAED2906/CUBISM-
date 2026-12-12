package dev.cubism.time;

import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.CelestialWorlds;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;

import java.util.function.Supplier;

/**
 * One sun for the whole cube. The cube turns once a day about its diagonal (1, 1, 1) under a fixed sun, so every face
 * gets the same day, shifted in time: noon on UP is 4000 ticks after noon on WEST, and DOWN has midnight then. Each
 * face samples daylight at its own local time, so the sky, light, mobs and beds follow the local sun.
 * The sun of a face rises and sets at the vanilla times, but stands 54.7 degrees high at noon, not overhead.
 */
public final class CubeTime {
	public static final int DAY_TICKS = 24000;
	private static final int NOON = 6000;
	private static final double CORNER_REACH = 0.5;
	/**
	 * Over this many blocks before an edge, the local time blends toward the time of the neighbor face. It is half way
	 * at the diagonal, where the camera crosses, so the sky has no step there.
	 */
	public static final int EDGE_BLEND = 32;
	/** Local times closer than this share one sky darkening value per tick. */
	private static final int DARKEN_STEP = 20;

	// The sun moves from U toward V in the plane normal to the axis. U is where the sun stands at noon on UP.
	private static final double[] AXIS = {1.0 / Math.sqrt(3.0), 1.0 / Math.sqrt(3.0), 1.0 / Math.sqrt(3.0)};
	private static final double[] U = {-1.0 / Math.sqrt(6.0), 2.0 / Math.sqrt(6.0), -1.0 / Math.sqrt(6.0)};
	private static final double[] V = {-1.0 / Math.sqrt(2.0), 0.0, 1.0 / Math.sqrt(2.0)};

	private CubeTime() {}

	/**
	 * Ticks to add to the clock for the local time at a storage position. The time follows the direction of the rounded
	 * cube surface under the position, which is the face normal except near the edges.
	 */
	public static int offsetTicks(SeamLayout layout, double x, double y, double z) {
		return offsetTicks(layout, x, y, z, 0.0);
	}

	public static int offsetTicks(SeamLayout layout, double x, double y, double z, double orbitTicks) {
		return offsetTicks(layout, x, y, z, orbitTicks, layout.solarTicks(orbitTicks));
	}

	public static int offsetTicks(SeamLayout layout, double x, double y, double z, double orbitTicks, double clockTicks) {
		int face = layout.regionOrFace(Mth.floor(x), Mth.floor(z));
		double[] e = surfaceNormal(layout, x, y, z);
		double ex = e[0], ey = e[1], ez = e[2];
		int[] m = layout.rotation(face);
		Vec3 local = new Vec3(m[0] * ex + m[1] * ey + m[2] * ez,
			m[3] * ex + m[4] * ey + m[5] * ez, m[6] * ex + m[7] * ey + m[8] * ez);

		if (!layout.isCompanion()) {
			ex = local.x;
			ey = local.y;
			ez = local.z;
			double u = ex * U[0] + ey * U[1] + ez * U[2];
			double v = ex * V[0] + ey * V[1] + ez * V[2];
			double phase = Math.atan2(v, u);
			double offset = -phase / (2.0 * Math.PI) * DAY_TICKS;
			double reach = Math.sqrt((u * u + v * v) / (ex * ex + ey * ey + ez * ez));
			if (reach < CORNER_REACH) {
				// The height of the sun is reach * cos(fromNoon). The time with the same height, if the sun rose to CORNER_REACH.
				double fromNoon = Math.toRadians(Mth.wrapDegrees((clockTicks + offset - NOON) / DAY_TICKS * 360.0));
				double localAngle = Math.copySign(Math.acos(reach / CORNER_REACH * Math.cos(fromNoon)), fromNoon);
				offset += (localAngle - fromNoon) / (2.0 * Math.PI) * DAY_TICKS;
			}
			return (int) Math.round(offset);
		}
		var pose = layout.pose(orbitTicks);
		Vec3 normal = pose.toSpaceDirection(local).normalize();
		Vec3 sun = sunDirection(layout, orbitTicks);
		double rise = Math.acos(Math.clamp(normal.dot(sun) * Math.sqrt(1.5), -1.0, 1.0)) * DAY_TICKS / (2.0 * Math.PI);
		double sign = sun.cross(new Vec3(AXIS[0], AXIS[1], AXIS[2])).dot(normal) >= 0.0 ? -1.0 : 1.0;
		return (int) Math.round(NOON + sign * rise - (layout.solarTicks(orbitTicks) % DAY_TICKS));
	}

	/**
	 * The direction of the rounded cube surface under a position, in the storage frame of the position's face. It is not
	 * normalized. The sun is above the horizon of a position exactly when it is on this side of the plane normal to it.
	 */
	public static double[] surfaceNormal(SeamLayout layout, double x, double y, double z) {
		int face = layout.regionOrFace(Mth.floor(x), Mth.floor(z));
		double inner = layout.radius - EDGE_BLEND;
		// The center of the cube is the center of a block, as in SeamLayout.crossingFace. From the block corner, the two
		// faces of an edge would put it half a block apart, a step of about 25 ticks at each crossing.
		double ex = beyond(x - layout.offsetX(face) - 0.5, inner);
		double ey = beyond(y - layout.offsetY(face) - 0.5, inner);
		double ez = beyond(z - layout.offsetZ(face) - 0.5, inner);
		if (ex == 0.0 && ey == 0.0 && ez == 0.0) {
			ey = 1.0;
		}
		return new double[] {ex, ey, ez};
	}

	private static double beyond(double value, double limit) {
		return value - Mth.clamp(value, -limit, limit);
	}

	/**
	 * The rotation from the sky frame of vanilla, where the sun is at +Y, into the storage frame of a face. The stars
	 * keep their place relative to the sun, and the moon is opposite to it.
	 */
	public static Matrix3f celestial(SeamLayout layout, int face, double orbitTicks) {
		var pose = layout.pose(orbitTicks);
		Vec3 sun = sunDirection(layout, orbitTicks);
		Vec3 side = sun.cross(new Vec3(AXIS[0], AXIS[1], AXIS[2])).normalize();
		Vec3 axis = side.cross(sun);
		Vec3 localSide = pose.toLocalDirection(side);
		Vec3 localSun = pose.toLocalDirection(sun);
		Vec3 localAxis = pose.toLocalDirection(axis);
		int[] m = layout.rotation(face);
		Matrix3f result = new Matrix3f();
		for (int row = 0; row < 3; row++) {
			result.setRowColumn(row, 0, (float) (m[row] * localSide.x + m[3 + row] * localSide.y + m[6 + row] * localSide.z));
			result.setRowColumn(row, 1, (float) (m[row] * localSun.x + m[3 + row] * localSun.y + m[6 + row] * localSun.z));
			result.setRowColumn(row, 2, (float) (m[row] * localAxis.x + m[3 + row] * localAxis.y + m[6 + row] * localAxis.z));
		}
		return result;
	}

	public static Vec3 sunDirection(SeamLayout layout, double ticks) {
		if (CelestialWorlds.SUN != null) {
			return CelestialWorlds.SUN.directionFrom(layout.pose(ticks));
		}
		double angle = (layout.solarTicks(ticks) - NOON) * 2.0 * Math.PI / DAY_TICKS;
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		return new Vec3(cos * U[0] + sin * V[0], cos * U[1] + sin * V[1], cos * U[2] + sin * V[2]);
	}

	/** Ticks until the next local morning at a position, when sleepers wake. */
	public static int ticksToMorning(SeamLayout layout, long clockTicks, Vec3 pos, long gameTime) {
		return Math.floorMod(-(clockTicks + offsetTicks(layout, pos.x, pos.y, pos.z, gameTime, clockTicks)), DAY_TICKS);
	}

	/** Runs an action with the sky darkening of the level at the local time of a position. */
	public static void at(Level level, double x, double y, double z, Runnable action) {
		at(level, x, y, z, () -> {
			action.run();
			return null;
		});
	}

	/**
	 * Runs an action with the sky darkening of the level at the local time of a position. Vanilla reads one darkening
	 * value for the whole level in many places without a position, such as {@code isBrightOutside} in mob goals, so
	 * the level holds the local value while the entity, chunk or block entity ticks.
	 */
	public static <T> T at(Level level, double x, double y, double z, Supplier<T> action) {
		CubeTimeLevel access = (CubeTimeLevel) level;
		State state = access.cubism$cubeTime();
		SeamLayout layout = state == null ? null : SeamLayout.at(level, Mth.floor(x), Mth.floor(z));
		if (layout == null) {
			return action.get();
		}
		int offset = offsetTicks(layout, x, y, z, level.getGameTime(), level.getLevelData().getDayTime());
		int previous = access.cubism$skyDarken();
		access.cubism$setSkyDarken(state.darken(offset));
		try {
			return state.sampleAt(level.getLevelData().getDayTime() + offset, action);
		} finally {
			access.cubism$setSkyDarken(previous);
		}
	}

	/** The sky darkening at the local time of a position, as {@link Level#getSkyDarken} gives it in vanilla. */
	public static int darkenAt(Level level, double x, double y, double z) {
		State state = ((CubeTimeLevel) level).cubism$cubeTime();
		SeamLayout layout = state == null ? null : SeamLayout.at(level, Mth.floor(x), Mth.floor(z));
		return layout == null ? level.getSkyDarken() : state.darken(offsetTicks(layout, x, y, z, level.getGameTime(), level.getLevelData().getDayTime()));
	}

	public static final class State {
		private final Level level;
		private final Int2IntOpenHashMap darkenByOffset = new Int2IntOpenHashMap();
		private long darkenTick = Long.MIN_VALUE;
		private long baseDayTime = Long.MIN_VALUE;
		private long forcedTicks;
		private boolean forced;

		public State(Level level) {
			this.level = level;
		}

		public long dayTime(long vanilla) {
			return this.forced ? this.forcedTicks : vanilla;
		}

		public <T> T sampleAt(long ticks, Supplier<T> action) {
			long previousTicks = this.forcedTicks;
			boolean previous = this.forced;
			this.forcedTicks = ticks;
			this.forced = true;
			try {
				return action.get();
			} finally {
				this.forcedTicks = previousTicks;
				this.forced = previous;
			}
		}

		private int darken(int offset) {
			long dayTime = this.level.getLevelData().getDayTime();
			if (this.level.getGameTime() != this.darkenTick || dayTime != this.baseDayTime) {
				this.darkenTick = this.level.getGameTime();
				this.baseDayTime = dayTime;
				this.darkenByOffset.clear();
			}
			int key = Math.floorMod(Math.round(offset / (float) DARKEN_STEP) * DARKEN_STEP, DAY_TICKS);
			return this.darkenByOffset.computeIfAbsent(key, k -> {
				// Match Level.updateSkyBrightness, including weather, at the face's time of day.
				double rain = 1.0 - this.level.getRainLevel(1.0F) * 5.0 / 16.0;
				double thunder = 1.0 - this.level.getThunderLevel(1.0F) * 5.0 / 16.0;
				float angle = this.level.dimensionType().timeOfDay(dayTime + k) * (float) (Math.PI * 2);
				double sun = 0.5 + 2.0 * Mth.clamp(Mth.cos(angle), -0.25, 0.25);
				return (int) ((1.0 - sun * rain * thunder) * 11.0);
			});
		}
	}
}
