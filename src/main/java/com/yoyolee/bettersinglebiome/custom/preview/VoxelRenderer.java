package com.yoyolee.bettersinglebiome.custom.preview;

import java.util.Arrays;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Draws blocks as shaded cubes into a pixel buffer: an orthographic view turned by {@code yaw} around
 * the vertical axis and tilted by {@code pitch}, with a depth buffer. Plain Java, so the same picture
 * can be drawn in the editor and checked in tests.
 */
public final class VoxelRenderer {
	/** A block to draw: its colour (0xRRGGBB) and whether it is a small, non-solid block such as a flower. */
	public record Voxel(int color, boolean small) {
	}

	private VoxelRenderer() {
	}

	/**
	 * @param zoom 1 fits the whole shape into the image
	 * @return ARGB pixels, row by row; {@code background} where nothing was drawn
	 */
	public static int[] render(
		final Map<BlockPos, Voxel> voxels, final int width, final int height, final double yaw, final double pitch, final double zoom,
		final int background
	) {
		int[] pixels = new int[width * height];
		Arrays.fill(pixels, background);
		if (voxels.isEmpty()) {
			return pixels;
		}
		double[] depth = new double[width * height];
		Arrays.fill(depth, Double.NEGATIVE_INFINITY);
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		for (BlockPos pos : voxels.keySet()) {
			minX = Math.min(minX, pos.getX());
			minY = Math.min(minY, pos.getY());
			minZ = Math.min(minZ, pos.getZ());
			maxX = Math.max(maxX, pos.getX());
			maxY = Math.max(maxY, pos.getY());
			maxZ = Math.max(maxZ, pos.getZ());
		}
		double cx = (minX + maxX + 1) / 2.0, cy = (minY + maxY + 1) / 2.0, cz = (minZ + maxZ + 1) / 2.0;
		double radius = 0.5 * Math.sqrt(sq(maxX - minX + 1) + sq(maxY - minY + 1) + sq(maxZ - minZ + 1));
		double scale = Math.min(width, height) / 2.0 * 0.95 / Math.max(radius, 1.0) * zoom;
		View view = new View(Math.cos(yaw), Math.sin(yaw), Math.cos(pitch), Math.sin(pitch), cx, cy, cz, scale, width / 2.0, height / 2.0);

		for (Map.Entry<BlockPos, Voxel> entry : voxels.entrySet()) {
			BlockPos pos = entry.getKey();
			Voxel voxel = entry.getValue();
			double inset = voxel.small() ? 0.2 : 0.0;
			for (Direction face : Direction.values()) {
				if (!voxel.small()) {
					Voxel neighbour = voxels.get(pos.relative(face));
					if (neighbour != null && !neighbour.small()) {
						continue;
					}
				}
				// Back faces point away from the viewer.
				double[] normal = view.rotate(face.getStepX(), face.getStepY(), face.getStepZ());
				if (normal[2] <= 0.0) {
					continue;
				}
				double[][] corners = faceCorners(pos, face, inset);
				double[][] screen = new double[4][];
				for (int i = 0; i < 4; i++) {
					screen[i] = view.project(corners[i][0], corners[i][1], corners[i][2]);
				}
				int color = shade(voxel.color(), switch (face) {
					case UP -> 1.0;
					case DOWN -> 0.5;
					case NORTH, SOUTH -> 0.72;
					case EAST, WEST -> 0.86;
				});
				// Face corners in order around it, so (u, v) of corners 0..3 are (0,0), (1,0), (1,1), (0,1).
				int edge = shade(color, 0.78);
				double border = Math.min(0.12, 1.5 / scale);
				triangle(pixels, depth, width, height, screen[0], screen[1], screen[2], UV0, UV1, UV2, color, edge, border);
				triangle(pixels, depth, width, height, screen[0], screen[2], screen[3], UV0, UV2, UV3, color, edge, border);
			}
		}
		return pixels;
	}

	private static final double[] UV0 = {0.0, 0.0};
	private static final double[] UV1 = {1.0, 0.0};
	private static final double[] UV2 = {1.0, 1.0};
	private static final double[] UV3 = {0.0, 1.0};

	private static double sq(final double value) {
		return value * value;
	}

	private record View(double cosYaw, double sinYaw, double cosPitch, double sinPitch, double cx, double cy, double cz, double scale, double ox, double oy) {
		double[] rotate(final double x, final double y, final double z) {
			double x1 = x * this.cosYaw - z * this.sinYaw;
			double z1 = x * this.sinYaw + z * this.cosYaw;
			double y2 = y * this.cosPitch - z1 * this.sinPitch;
			double z2 = y * this.sinPitch + z1 * this.cosPitch;
			return new double[]{x1, y2, z2};
		}

		/** Screen x, screen y and depth (larger is closer). */
		double[] project(final double x, final double y, final double z) {
			double[] r = this.rotate(x - this.cx, y - this.cy, z - this.cz);
			return new double[]{this.ox + r[0] * this.scale, this.oy - r[1] * this.scale, r[2]};
		}
	}

	/** The four corners of one face, in order around it. */
	private static double[][] faceCorners(final BlockPos pos, final Direction face, final double inset) {
		double x0 = pos.getX() + inset, x1 = pos.getX() + 1 - inset;
		double y0 = pos.getY(), y1 = pos.getY() + 1 - inset * 2;
		double z0 = pos.getZ() + inset, z1 = pos.getZ() + 1 - inset;
		return switch (face) {
			case UP -> new double[][]{{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
			case DOWN -> new double[][]{{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}};
			case NORTH -> new double[][]{{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}};
			case SOUTH -> new double[][]{{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
			case WEST -> new double[][]{{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}};
			case EAST -> new double[][]{{x1, y0, z0}, {x1, y0, z1}, {x1, y1, z1}, {x1, y1, z0}};
		};
	}

	private static int shade(final int color, final double light) {
		int r = (int) Math.min(255, ((color >> 16) & 0xFF) * light);
		int g = (int) Math.min(255, ((color >> 8) & 0xFF) * light);
		int b = (int) Math.min(255, (color & 0xFF) * light);
		return 0xFF000000 | r << 16 | g << 8 | b;
	}

	/**
	 * Fills a triangle with the depth test, by edge functions over its bounding box. Pixels within
	 * {@code border} of the face's edge get {@code edgeColor}, so neighbouring blocks of one colour stay countable.
	 */
	private static void triangle(
		final int[] pixels, final double[] depth, final int width, final int height, final double[] a, final double[] b, final double[] c,
		final double[] uvA, final double[] uvB, final double[] uvC, final int color, final int edgeColor, final double border
	) {
		double area = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
		if (Math.abs(area) < 1e-9) {
			return;
		}
		int x0 = Math.max(0, (int) Math.floor(Math.min(a[0], Math.min(b[0], c[0]))));
		int x1 = Math.min(width - 1, (int) Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
		int y0 = Math.max(0, (int) Math.floor(Math.min(a[1], Math.min(b[1], c[1]))));
		int y1 = Math.min(height - 1, (int) Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
		for (int y = y0; y <= y1; y++) {
			double py = y + 0.5;
			for (int x = x0; x <= x1; x++) {
				double px = x + 0.5;
				double w0 = ((b[0] - px) * (c[1] - py) - (b[1] - py) * (c[0] - px)) / area;
				double w1 = ((c[0] - px) * (a[1] - py) - (c[1] - py) * (a[0] - px)) / area;
				double w2 = 1.0 - w0 - w1;
				if (w0 < -1e-6 || w1 < -1e-6 || w2 < -1e-6) {
					continue;
				}
				double z = w0 * a[2] + w1 * b[2] + w2 * c[2];
				int index = y * width + x;
				if (z > depth[index]) {
					depth[index] = z;
					double u = w0 * uvA[0] + w1 * uvB[0] + w2 * uvC[0];
					double v = w0 * uvA[1] + w1 * uvB[1] + w2 * uvC[1];
					boolean edge = u < border || u > 1.0 - border || v < border || v > 1.0 - border;
					pixels[index] = edge ? edgeColor : color;
				}
			}
		}
	}
}
