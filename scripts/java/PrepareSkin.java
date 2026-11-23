import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Build-time legacy zombie -> wide player skin conversion; no work in server ticks or shaders. */
public final class PrepareSkin {
    private static final String SKIN = "assets/govnoshevanie2/textures/entity/phaseleon_zombie.png";
    private static final String[] PARTS = {"head", "body", "right leg", "right arm", "left leg", "left arm"};
    // Each base cuboid has two end faces and a strip of four side faces. Overlay layers are excluded.
    private static final int[][][] FACES = {
            {{8, 0, 16, 8}, {0, 8, 32, 8}},
            {{20, 16, 16, 4}, {16, 20, 24, 12}},
            {{4, 16, 8, 4}, {0, 20, 16, 12}},
            {{44, 16, 8, 4}, {40, 20, 16, 12}},
            {{20, 48, 8, 4}, {16, 52, 16, 12}},
            {{36, 48, 8, 4}, {32, 52, 16, 12}}
    };
    // Vanilla SkinTextureDownloader.processLegacySkin: source x/y, destination x/y, width/height.
    // NativeImage's same-image overload uses destination OFFSETS; these are absolute destinations.
    private static final int[][] MIRRORED_FACES = {
            {4, 16, 20, 48, 4, 4}, {8, 16, 24, 48, 4, 4},
            {0, 20, 24, 52, 4, 12}, {4, 20, 20, 52, 4, 12},
            {8, 20, 16, 52, 4, 12}, {12, 20, 28, 52, 4, 12},
            {44, 16, 36, 48, 4, 4}, {48, 16, 40, 48, 4, 4},
            {40, 20, 40, 52, 4, 12}, {44, 20, 36, 52, 4, 12},
            {48, 20, 32, 52, 4, 12}, {52, 20, 44, 52, 4, 12}
    };

    public static void main(String[] args) throws IOException {
        if (args.length != 2) throw new IllegalArgumentException("source.png output.png | --verify mod.jar");
        if (args[0].equals("--verify")) {
            try (var jar = new ZipFile(args[1])) {
                var entry = jar.getEntry(SKIN);
                if (entry == null) throw new IOException("Missing packaged skin: " + SKIN);
                try (var input = jar.getInputStream(entry)) { verify(ImageIO.read(input)); }
            }
            System.out.println("Skin UV PASS: six complete opaque base cuboids and shader marker.");
            return;
        }
        var image = ImageIO.read(Path.of(args[0]).toFile());
        checkSize(image);
        if (transparent(image, 4) && transparent(image, 5)) {
            for (var face : MIRRORED_FACES) {
                for (int y = 0; y < face[5]; y++) {
                    for (int x = 0; x < face[4]; x++) {
                        image.setRGB(face[2] + face[4] - 1 - x, face[3] + y,
                                image.getRGB(face[0] + x, face[1] + y));
                    }
                }
            }
        }
        verify(image);
        if (!ImageIO.write(image, "png", Path.of(args[1]).toFile())) throw new IOException("PNG encoder unavailable");
    }

    private static boolean transparent(BufferedImage image, int part) {
        for (var face : FACES[part]) {
            for (int y = face[1]; y < face[1] + face[3]; y++) {
                for (int x = face[0]; x < face[0] + face[2]; x++) {
                    if ((image.getRGB(x, y) >>> 24) != 0) return false;
                }
            }
        }
        return true;
    }

    private static void checkSize(BufferedImage image) throws IOException {
        if (image == null || image.getWidth() != 64 || image.getHeight() != 64) {
            throw new IOException("Phaseleon skin must be 64x64");
        }
    }

    private static void verify(BufferedImage image) throws IOException {
        checkSize(image);
        for (int part = 0; part < FACES.length; part++) {
            for (var face : FACES[part]) {
                for (int y = face[1]; y < face[1] + face[3]; y++) {
                    for (int x = face[0]; x < face[0] + face[2]; x++) {
                        if ((image.getRGB(x, y) >>> 24) != 255) {
                            throw new IOException("Transparent base skin face: " + PARTS[part] + " at " + x + "," + y);
                        }
                    }
                }
            }
        }
        if (image.getRGB(63, 63) != 0xFDB81EFF) throw new IOException("Phase shader marker changed");
    }
}
