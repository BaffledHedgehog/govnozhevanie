import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Build-time skin conversion and tagged texture preparation; source artwork stays unchanged. */
public final class PrepareSkin {
    private static final String SKIN = "assets/govnoshevanie2/textures/entity/phaseleon_zombie.png";
    private static final String ORE = "assets/govnoshevanie2/textures/block/serenotenous_ore.png";
    private static final String REACTING_ORE = "assets/govnoshevanie2/textures/block/serenotenous_ore_reacting.png";
    private static final String SCOPE_CONTROL = "assets/govnoshevanie2/textures/item/scope_control.png";
    private static final String PHANTOM_PEARL = "assets/govnoshevanie2/textures/item/phantom_ender_pearl.png";
    private static final String ECHO_SKIN = "assets/govnoshevanie2/textures/item/phaseleon_echo.png";
    private static final String VANILLA_PEARL = "assets/minecraft/textures/item/ender_pearl.png";
    private static final String VANILLA_SCOPE = "assets/minecraft/textures/misc/spyglass_scope.png";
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
        if (args.length == 4 && args[0].equals("--ronin-skins")) {
            try (var vanilla = new ZipFile(clientJar().toFile())) {
                String path = "assets/minecraft/textures/entity/enderman/enderman.png";
                try (var input = vanilla.getInputStream(vanilla.getEntry(path))) {
                    java.nio.file.Files.copy(input, Path.of(args[1]), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                var image = read(vanilla, path);
                for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
                    int pixel = image.getRGB(x, y);
                    if ((pixel >>> 24) != 0) image.setRGB(x, y, (pixel & 0xFFFFFF) | (253 << 24));
                }
                write(image, args[2]);
                try (var input = vanilla.getInputStream(vanilla.getEntry("assets/minecraft/textures/entity/enderman/enderman_eyes.png"))) {
                    java.nio.file.Files.copy(input, Path.of(args[3]), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
            return;
        }
        if (args.length == 2 && args[0].equals("--verify")) {
            try (var jar = new ZipFile(args[1])) {
                var entry = jar.getEntry(SKIN);
                if (entry == null) throw new IOException("Missing packaged skin: " + SKIN);
                try (var input = jar.getInputStream(entry)) { verify(ImageIO.read(input)); }
                var convertedSkin = read(jar, SKIN);
                var echoSkin = read(jar, ECHO_SKIN);
                verifyEchoSkin(convertedSkin, echoSkin);
                var ore = read(jar, ORE);
                var reactingOre = read(jar, REACTING_ORE);
                verifyReactingOre(ore, reactingOre);
                verifyScopeControl(read(jar, SCOPE_CONTROL));
                var pearl = read(jar, PHANTOM_PEARL);
                try (var vanilla = new ZipFile(clientJar().toFile())) {
                    var source = read(vanilla, VANILLA_PEARL);
                    if (pearl.getWidth() != source.getWidth() || pearl.getHeight() != source.getHeight())
                        throw new IOException("Phantom pearl dimensions changed");
                    for (int y = 0; y < pearl.getHeight(); y++) for (int x = 0; x < pearl.getWidth(); x++) {
                        int pixel = source.getRGB(x, y);
                        int expected = (pixel & 0x00FFFFFF) | ((pixel >>> 24) == 0 ? 0 : 20 << 24);
                        if (pearl.getRGB(x, y) != expected) throw new IOException("Phantom pearl RGBA contract changed");
                    }
                }
            }
            System.out.println("Texture markers PASS: skin, echo skin, reacting ore, scope control, and phantom pearl RGBA.");
            return;
        }
        if (args.length == 3 && args[0].equals("--echo-skin")) {
            var source = ImageIO.read(Path.of(args[1]).toFile());
            checkSize(source);
            var output = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < source.getHeight(); y++) for (int x = 0; x < source.getWidth(); x++) {
                int pixel = source.getRGB(x, y);
                output.setRGB(x, y, (pixel & 0x00FFFFFF) | ((pixel >>> 24) == 0 ? 0 : 253 << 24));
            }
            verifyEchoSkin(source, output);
            write(output, args[2]);
            return;
        }
        if (args.length == 2 && args[0].equals("--phantom-pearl")) {
            try (var vanilla = new ZipFile(clientJar().toFile())) {
                var source = read(vanilla, VANILLA_PEARL);
                var image = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
                    int pixel = source.getRGB(x, y);
                    image.setRGB(x, y, (pixel & 0x00FFFFFF) | ((pixel >>> 24) == 0 ? 0 : 20 << 24));
                }
                write(image, args[1]);
            }
            return;
        }
        if (args.length == 2 && args[0].equals("--scope-overlay")) {
            try (var vanilla = new ZipFile(clientJar().toFile())) {
                write(read(vanilla, VANILLA_SCOPE), args[1]);
            }
            return;
        }
        if (args.length == 3 && args[0].equals("--reacting-ore")) {
            var source = ImageIO.read(Path.of(args[1]).toFile());
            var output = transformReactingOre(source);
            verifyReactingOre(source, output);
            write(output, args[2]);
            return;
        }
        if (args.length == 2 && args[0].equals("--scope-control")) {
            var output = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) output.setRGB(x, y, 0xFAFFFFFF);
            }
            verifyScopeControl(output);
            write(output, args[1]);
            return;
        }
        if (args.length != 2) throw new IllegalArgumentException(
                "source.png output.png | --echo-skin source.png output.png | --reacting-ore source.png output.png | --scope-control output.png | --verify mod.jar");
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
        write(image, args[1]);
    }

    private static Path clientJar() {
        return Path.of(System.getProperty("user.home"), ".gradle", "caches", "fabric-loom", "26.3", "minecraft-client.jar");
    }

    private static BufferedImage read(ZipFile jar, String path) throws IOException {
        var entry = jar.getEntry(path);
        if (entry == null) throw new IOException("Missing packaged texture: " + path);
        try (var input = jar.getInputStream(entry)) {
            var image = ImageIO.read(input);
            if (image == null) throw new IOException("Invalid packaged PNG: " + path);
            return image;
        }
    }

    private static void write(BufferedImage image, String path) throws IOException {
        if (!ImageIO.write(image, "png", Path.of(path).toFile())) throw new IOException("PNG encoder unavailable");
    }

    private static BufferedImage transformReactingOre(BufferedImage source) throws IOException {
        if (source == null) throw new IOException("Invalid source ore PNG");
        var output = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int pixel = source.getRGB(x, y);
                if ((pixel >>> 24) == 255) pixel = (pixel & 0x00FFFFFF) | (251 << 24);
                output.setRGB(x, y, pixel);
            }
        }
        return output;
    }

    private static void verifyReactingOre(BufferedImage source, BufferedImage output) throws IOException {
        if (source == null || output == null || source.getWidth() != output.getWidth()
                || source.getHeight() != output.getHeight()) throw new IOException("Reacting ore dimensions changed");
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int before = source.getRGB(x, y);
                int after = output.getRGB(x, y);
                int alpha = before >>> 24;
                int expectedAlpha = alpha == 255 ? 251 : alpha;
                if ((after & 0x00FFFFFF) != (before & 0x00FFFFFF) || (after >>> 24) != expectedAlpha) {
                    throw new IOException("Reacting ore marker mismatch at " + x + "," + y);
                }
            }
        }
    }

    private static void verifyScopeControl(BufferedImage image) throws IOException {
        if (image == null || image.getWidth() != 16 || image.getHeight() != 16) {
            throw new IOException("Scope control marker must be 16x16");
        }
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                if (image.getRGB(x, y) != 0xFAFFFFFF) throw new IOException("Scope control marker changed at " + x + "," + y);
            }
        }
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

    private static void verifyEchoSkin(BufferedImage source, BufferedImage output) throws IOException {
        checkSize(source);
        checkSize(output);
        for (int y = 0; y < source.getHeight(); y++) for (int x = 0; x < source.getWidth(); x++) {
            int before = source.getRGB(x, y);
            int after = output.getRGB(x, y);
            int expectedAlpha = (before >>> 24) == 0 ? 0 : 253;
            if ((after & 0x00FFFFFF) != (before & 0x00FFFFFF) || (after >>> 24) != expectedAlpha) {
                throw new IOException("Echo skin RGBA mismatch at " + x + "," + y);
            }
        }
        for (int part = 0; part < FACES.length; part++) for (var face : FACES[part]) {
            for (int y = face[1]; y < face[1] + face[3]; y++) for (int x = face[0]; x < face[0] + face[2]; x++) {
                int pixel = output.getRGB(x, y);
                if ((pixel >>> 24) != 253 || (pixel & 0x00FFFFFF) != (source.getRGB(x, y) & 0x00FFFFFF)) {
                    throw new IOException("Echo base skin face mismatch: " + PARTS[part] + " at " + x + "," + y);
                }
            }
        }
    }
}
