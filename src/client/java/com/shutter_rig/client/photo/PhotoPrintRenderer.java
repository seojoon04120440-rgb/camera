package com.shutter_rig.client.photo;

import java.util.UUID;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;

import com.shutter_rig.photo.PhotoPrintItem;

/**
 * 인화 사진: 흰 인화지 테두리 위에 사진. 앞면은 +Z (액자·GUI·손 모두 이쪽이 보이게 표시 변환을 맞춤), 뒷면은 종이.
 */
public class PhotoPrintRenderer implements BuiltinItemRendererRegistry.DynamicItemRenderer {
	@Override
	public void render(ItemStack stack, ModelTransformationMode mode, MatrixStack matrices, VertexConsumerProvider buffers, int light, int overlay) {
		UUID id = PhotoPrintItem.photo(stack);
		Identifier tex = id == null ? null : PhotoCache.texture(id);
		float aspect = id == null ? 1.5f : PhotoCache.aspect(id);
		float w = 1.0f, h = w / aspect;
		float y0 = 0.5f - h / 2, y1 = 0.5f + h / 2;
		float z = 0.5f;
		MatrixStack.Entry e = matrices.peek();
		Matrix4f pos = e.getPositionMatrix();
		Matrix3f nrm = e.getNormalMatrix();
		float border = 0.045f;
		// 종이 (앞 테두리 + 뒷면)
		VertexConsumer paper = buffers.getBuffer(RenderLayer.getEntitySolid(PhotoCache.BACK));
		quad(paper, pos, nrm, -0.0f, y0 - border, 1.0f, y1 + border, z - 0.002f, 1, light, overlay, false);
		quad(paper, pos, nrm, -0.0f, y0 - border, 1.0f, y1 + border, z - 0.004f, -1, light, overlay, false);
		// 사진
		VertexConsumer img = buffers.getBuffer(RenderLayer.getEntitySolid(tex != null ? tex : PhotoCache.LOADING));
		quad(img, pos, nrm, border, y0 + border * 0.2f, 1.0f - border, y1 - border * 0.2f, z, 1, light, overlay, true);
	}

	/** facing = +1 이면 +Z 를 보는 면, -1 이면 -Z. */
	private static void quad(VertexConsumer vc, Matrix4f pos, Matrix3f nrm, float x0, float y0, float x1, float y1, float z, int facing,
			int light, int overlay, boolean photo) {
		if (facing > 0) {
			v(vc, pos, nrm, x0, y0, z, 0, 1, 1, light, overlay);
			v(vc, pos, nrm, x1, y0, z, 1, 1, 1, light, overlay);
			v(vc, pos, nrm, x1, y1, z, 1, 0, 1, light, overlay);
			v(vc, pos, nrm, x0, y1, z, 0, 0, 1, light, overlay);
		} else {
			v(vc, pos, nrm, x1, y0, z, 0, 1, -1, light, overlay);
			v(vc, pos, nrm, x0, y0, z, 1, 1, -1, light, overlay);
			v(vc, pos, nrm, x0, y1, z, 1, 0, -1, light, overlay);
			v(vc, pos, nrm, x1, y1, z, 0, 0, -1, light, overlay);
		}
	}

	private static void v(VertexConsumer vc, Matrix4f pos, Matrix3f nrm, float x, float y, float z, float u, float vv, int nz, int light, int overlay) {
		vc.vertex(pos, x, y, z).color(255, 255, 255, 255).texture(u, vv).overlay(overlay).light(light).normal(nrm, 0f, 0f, nz).next();
	}
}
