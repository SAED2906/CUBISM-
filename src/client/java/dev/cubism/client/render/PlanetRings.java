package dev.cubism.client.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cubism.cube.PlanetDefinition;
import dev.cubism.cube.SeamLayout;
import net.minecraft.util.FastColor.ARGB32;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/** A shared annulus mesh. Each planet supplies its radii, tilt and color through the sky uniforms. */
final class PlanetRings {
	private static final int SIDES = 128;
	private static final int VERTICES = SIDES * 6;
	private static @Nullable CelestialMesh mesh;

	private PlanetRings() {}

	static void prepare() {
		if (mesh != null && !mesh.isClosed()) {
			return;
		}
		try (var bytes = new ByteBufferBuilder(VERTICES * DefaultVertexFormat.POSITION.getVertexSize())) {
			var builder = new BufferBuilder(bytes, VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
			float x = 1.0F, z = 0.0F;
			for (int i = 1; i <= SIDES; i++) {
				double angle = 2.0 * Math.PI * i / SIDES;
				float nextX = (float) Math.cos(angle), nextZ = (float) Math.sin(angle);
				builder.addVertex(x, 0, z);
				builder.addVertex(x, 1, z);
				builder.addVertex(nextX, 1, nextZ);
				builder.addVertex(x, 0, z);
				builder.addVertex(nextX, 1, nextZ);
				builder.addVertex(nextX, 0, nextZ);
				x = nextX;
				z = nextZ;
			}
			try (var vertices = builder.buildOrThrow()) {
				mesh = CelestialMesh.upload(DefaultVertexFormat.POSITION, vertices.vertexBuffer());
			}
		}
	}

	static void draw(Matrix4f modelView, Matrix4f projection, Matrix4f frame, Vector3f sun, SeamLayout layout, PlanetDefinition.Rings rings, boolean foreground) {
		CelestialMesh vertices = mesh;
		if (vertices == null || vertices.isClosed()) {
			return;
		}
		var ringFrame = new Matrix4f(frame).m03(rings.innerRadius() * layout.radius).m13(rings.outerRadius() * layout.radius)
			.m23((float) Math.toRadians(rings.tiltDegrees())).m33((float) (layout.radius * layout.polarScale()));
		int color = rings.color();
		var tint = new Vector4f((ARGB32.red(color) / 255.0F), (ARGB32.green(color) / 255.0F), (ARGB32.blue(color) / 255.0F), foreground ? 1.0F : -1.0F);
		var shader = CelestialShaders.RINGS;
		var program = shader.bind(modelView, projection, ringFrame, tint, sun, null);
		program.safeGetUniform("RingInnerColor").set(tint(rings.innerColor().orElse(color), rings.innerColor().isPresent()));
		program.safeGetUniform("RingOuterColor").set(tint(rings.outerColor().orElse(color), rings.outerColor().isPresent()));
		program.safeGetUniform("RingAppearance").set(rings.opacity(), rings.fill(), 0.0F, 0.0F);
		program.apply();
		try {
			vertices.bind();
			vertices.draw(0, VERTICES);
		} finally {
			CelestialMesh.unbind();
			program.clear();
		}
	}

	private static Vector4f tint(int color, boolean specified) {
		return new Vector4f(ARGB32.red(color) / 255.0F, ARGB32.green(color) / 255.0F, ARGB32.blue(color) / 255.0F,
			specified ? 1.0F : 0.0F);
	}
}
