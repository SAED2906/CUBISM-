package dev.cubism.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

final class SolarView {
	private static final ResourceLocation TEXTURE = ResourceLocation.withDefaultNamespace("textures/environment/sun.png");
	private static @Nullable CelestialMesh mesh;
	private static @Nullable AbstractTexture texture;

	private SolarView() {}

	static void prepare(int radius) {
		texture = Minecraft.getInstance().getTextureManager().getTexture(TEXTURE);
		if (mesh == null || mesh.isClosed()) {
			mesh = build(radius);
		}
	}

	static void draw(Matrix4f modelView, Matrix4f projection, Matrix4f frame, float exposure, float visibility) {
		CelestialMesh vertices = mesh;
		AbstractTexture sunTexture = texture;
		if (vertices == null || sunTexture == null) {
			return;
		}
		var program = CelestialShaders.SUN.bind(modelView, projection, frame, new Vector4f(exposure, visibility, 0, 0), null, sunTexture);
		RenderSystem.enableCull();
		try {
			vertices.bind();
			vertices.draw(0, 36);
		} finally {
			CelestialMesh.unbind();
			program.clear();
			RenderSystem.disableCull();
		}
	}

	private static CelestialMesh build(float radius) {
		try (var bytes = new ByteBufferBuilder(36 * DefaultVertexFormat.POSITION_TEX.getVertexSize())) {
			var buffer = new BufferBuilder(bytes, VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
			for (int axis = 0; axis < 3; axis++) {
				for (int sign : new int[] {-1, 1}) {
					int[] order = sign > 0 ? new int[] {0, 1, 3, 3, 2, 0} : new int[] {0, 2, 3, 3, 1, 0};
					for (int corner : order) {
						float u = corner & 1;
						float v = corner >> 1;
						var point = new Vector3f().setComponent(axis, sign * radius)
							.setComponent((axis + 1) % 3, (2.0F * u - 1.0F) * radius)
							.setComponent((axis + 2) % 3, (2.0F * v - 1.0F) * radius);
						buffer.addVertex(point.x, point.y, point.z).setUv(u, 1.0F - v);
					}
				}
			}
			try (var data = buffer.buildOrThrow()) {
				return CelestialMesh.upload(DefaultVertexFormat.POSITION_TEX, data.vertexBuffer());
			}
		}
	}
}
