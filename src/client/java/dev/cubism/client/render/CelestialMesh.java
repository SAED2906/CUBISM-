package dev.cubism.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL30;

/** Non-indexed sky meshes retain their per-face draw ranges on the 1.21.1 renderer. */
final class CelestialMesh implements AutoCloseable {
	private final int array;
	private int buffer;

	CelestialMesh(VertexFormat format, int size) {
		RenderSystem.assertOnRenderThread();
		this.array = GL30.glGenVertexArrays();
		this.buffer = GL30.glGenBuffers();
		BufferUploader.reset();
		GlStateManager._glBindVertexArray(this.array);
		GlStateManager._glBindBuffer(GL30.GL_ARRAY_BUFFER, this.buffer);
		GL30.glBufferData(GL30.GL_ARRAY_BUFFER, size, GL30.GL_STATIC_DRAW);
		format.setupBufferState();
		GlStateManager._glBindVertexArray(0);
		GlStateManager._glBindBuffer(GL30.GL_ARRAY_BUFFER, 0);
	}

	static CelestialMesh upload(VertexFormat format, ByteBuffer vertices) {
		CelestialMesh mesh = new CelestialMesh(format, vertices.remaining());
		mesh.write(0, vertices);
		return mesh;
	}

	void write(int offset, ByteBuffer vertices) {
		GlStateManager._glBindBuffer(GL30.GL_ARRAY_BUFFER, this.buffer);
		GL30.glBufferSubData(GL30.GL_ARRAY_BUFFER, offset, vertices);
		GlStateManager._glBindBuffer(GL30.GL_ARRAY_BUFFER, 0);
	}

	void bind() {
		BufferUploader.reset();
		GlStateManager._glBindVertexArray(this.array);
	}

	void draw(int first, int count) {
		GL30.glDrawArrays(GL30.GL_TRIANGLES, first, count);
	}

	static void unbind() {
		GlStateManager._glBindVertexArray(0);
	}

	boolean isClosed() {
		return this.buffer == 0;
	}

	@Override
	public void close() {
		RenderSystem.assertOnRenderThread();
		if (this.buffer != 0) {
			GlStateManager._glDeleteBuffers(this.buffer);
			GlStateManager._glDeleteVertexArrays(this.array);
			this.buffer = 0;
		}
	}
}
