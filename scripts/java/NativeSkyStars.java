package dev.govnoshevanie2;

import net.minecraft.util.RandomSource;
import org.joml.Matrix3f;
import org.joml.Vector3f;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Rasterizes Minecraft 26.3 SkyRenderer.buildStars into a sparse equirectangular
 * alpha map. This is a standalone technical asset generator; it creates no game,
 * graphics, or server objects.
 */
public final class NativeSkyStars {
    public static final int WIDTH = 4096;
    public static final int HEIGHT = 2048;
    private static final int SAMPLES = 4;
    private static final int SAMPLE_COUNT = SAMPLES * SAMPLES;
    private static final float SKY_RADIUS = 100.0F;
    private static final double PI = Math.PI;
    private static final double TWO_PI = Math.PI * 2.0;

    private NativeSkyStars() {}

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("usage: NativeSkyStars <output.png>");
        int stars = generate(Path.of(args[0]));
        System.out.println("NATIVE_SKY_STARS candidates=1500 accepted=" + stars
                + " size=" + WIDTH + "x" + HEIGHT + " samples=" + SAMPLE_COUNT);
    }

    public static int generate(Path output) throws IOException {
        int[] pixels = new int[WIDTH * HEIGHT];
        // This is the exact client renderer factory and seed used by buildStars.
        RandomSource random = RandomSource.createThreadLocalInstance(10842L);
        int accepted = 0;
        for (int i = 0; i < 1500; i++) {
            float x = random.nextFloat() * 2.0F - 1.0F;
            float y = random.nextFloat() * 2.0F - 1.0F;
            float z = random.nextFloat() * 2.0F - 1.0F;
            float size = 0.15F + random.nextFloat() * 0.1F;
            float lengthSquared = x * x + y * y + z * z;
            if (lengthSquared <= 0.010000001F || lengthSquared >= 1.0F) continue;

            Vector3f center = new Vector3f(x, y, z).normalize(SKY_RADIUS);
            float roll = (float) (random.nextDouble() * 3.1415927410125732D * 2.0D);
            Matrix3f rotation = new Matrix3f()
                    .rotateTowards(new Vector3f(center).negate(), new Vector3f(0.0F, 1.0F, 0.0F))
                    .rotateZ(-roll);

            // Preserve the exact native quad corner order and local coordinates.
            Vector3f[] vertices = {
                    new Vector3f(size, -size, 0.0F).mul(rotation).add(center),
                    new Vector3f(size, size, 0.0F).mul(rotation).add(center),
                    new Vector3f(-size, size, 0.0F).mul(rotation).add(center),
                    new Vector3f(-size, -size, 0.0F).mul(rotation).add(center)
            };
            rasterize(pixels, center, size, vertices);
            accepted++;
        }

        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        int[] imagePixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < pixels.length; i++) {
            int alpha = pixels[i];
            if (alpha != 0) imagePixels[i] = (alpha << 24) | 0x00FFFFFF;
        }
        Path parent = output.toAbsolutePath().normalize().getParent();
        if (parent != null) java.nio.file.Files.createDirectories(parent);
        if (!ImageIO.write(image, "png", output.toFile())) throw new IOException("PNG writer unavailable");
        return accepted;
    }

    private static void rasterize(int[] pixels, Vector3f center, float size, Vector3f[] vertices) {
        double centerLength = Math.sqrt((double) center.x * center.x + (double) center.y * center.y
                + (double) center.z * center.z);
        double nx = center.x / centerLength, ny = center.y / centerLength, nz = center.z / centerLength;
        double longitude = Math.atan2(nz, nx);
        double centerU = (longitude / TWO_PI + 0.5) * WIDTH;
        double[] us = new double[4], vs = new double[4];
        double minU = Double.POSITIVE_INFINITY, maxU = Double.NEGATIVE_INFINITY;
        double minV = Double.POSITIVE_INFINITY, maxV = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 4; i++) {
            Vector3f vertex = vertices[i];
            double length = Math.sqrt((double) vertex.x * vertex.x + (double) vertex.y * vertex.y
                    + (double) vertex.z * vertex.z);
            double vertexLon = Math.atan2(vertex.z, vertex.x);
            double deltaLon = wrapRadians(vertexLon - longitude);
            us[i] = centerU + deltaLon / TWO_PI * WIDTH;
            vs[i] = (0.5 - Math.asin(Math.clamp(vertex.y / length, -1.0, 1.0)) / PI) * HEIGHT;
            minU = Math.min(minU, us[i]); maxU = Math.max(maxU, us[i]);
            minV = Math.min(minV, vs[i]); maxV = Math.max(maxV, vs[i]);
        }

        int x0, x1;
        double horizontalRadius = Math.sqrt(nx * nx + nz * nz);
        if (horizontalRadius < 0.02 || maxU - minU > WIDTH * 0.45) {
            x0 = 0; x1 = WIDTH - 1;
        } else {
            x0 = (int) Math.floor(minU) - 2;
            x1 = (int) Math.ceil(maxU) + 2;
        }
        int y0 = Math.max(0, (int) Math.floor(minV) - 2);
        int y1 = Math.min(HEIGHT - 1, (int) Math.ceil(maxV) + 2);

        // The two native transformed edges are perpendicular and each spans 2*size.
        double ux = (vertices[1].x - vertices[0].x) / (2.0 * size);
        double uy = (vertices[1].y - vertices[0].y) / (2.0 * size);
        double uz = (vertices[1].z - vertices[0].z) / (2.0 * size);
        double vx = (vertices[2].x - vertices[1].x) / (2.0 * size);
        double vy = (vertices[2].y - vertices[1].y) / (2.0 * size);
        double vz = (vertices[2].z - vertices[1].z) / (2.0 * size);

        double[] offsets = new double[SAMPLES];
        for (int s = 0; s < SAMPLES; s++) offsets[s] = (s + 0.5) / SAMPLES;
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                int coverage = 0;
                for (int sy = 0; sy < SAMPLES; sy++) {
                    double v = (y + offsets[sy]) / HEIGHT;
                    double lat = (0.5 - v) * PI;
                    double cosLat = Math.cos(lat), rayY = Math.sin(lat);
                    for (int sx = 0; sx < SAMPLES; sx++) {
                        int wrappedX = Math.floorMod(x, WIDTH);
                        double lon = ((wrappedX + offsets[sx]) / WIDTH - 0.5) * TWO_PI;
                        double rayX = cosLat * Math.cos(lon), rayZ = cosLat * Math.sin(lon);
                        double denominator = rayX * nx + rayY * ny + rayZ * nz;
                        if (denominator <= 0.0) continue;
                        double t = SKY_RADIUS / denominator;
                        double dx = rayX * t - center.x;
                        double dy = rayY * t - center.y;
                        double dz = rayZ * t - center.z;
                        double localU = dx * ux + dy * uy + dz * uz;
                        double localV = dx * vx + dy * vy + dz * vz;
                        if (Math.abs(localU) <= size && Math.abs(localV) <= size) coverage++;
                    }
                }
                if (coverage == 0) continue;
                int alpha = (coverage * 255 + SAMPLE_COUNT / 2) / SAMPLE_COUNT;
                int index = y * WIDTH + Math.floorMod(x, WIDTH);
                if (alpha > pixels[index]) pixels[index] = alpha;
            }
        }
    }

    private static double wrapRadians(double value) {
        value %= TWO_PI;
        if (value <= -PI) value += TWO_PI;
        if (value > PI) value -= TWO_PI;
        return value;
    }
}
