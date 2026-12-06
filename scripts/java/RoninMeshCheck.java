import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.entity.Display;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Test-only geometry check for intersections between the Ronin katana and its visible mesh. */
public final class RoninMeshCheck {
    private static final String KATANA = "ronin_katana";
    private static final String[] BODY_PARTS = {
            "head", "body", "right_upper_arm", "right_lower_arm", "left_upper_arm", "left_lower_arm",
            "right_upper_leg", "right_lower_leg", "left_upper_leg", "left_lower_leg"
    };
    private static final float PIXEL = 1f / 16f;
    private static final float HIT_MARGIN = .02f;
    private static final float PALM_CUTOFF_Y = -10f / 16f;
    private static final double MAX_SAMPLE_STEP = 1.0 / 32.0;
    private static final Object MODEL_LOCK = new Object();
    private static volatile Path cachedRoot;
    private static volatile MeshSet cachedMeshes;

    private RoninMeshCheck() { }

    public static double headBodyGap(Map<String, Display.ItemDisplay> parts, Path root, float alpha) {
        var head = parts.get("ronin_enderman_head");
        var body = parts.get("ronin_enderman_body");
        if (head == null || body == null) throw new IllegalArgumentException("Missing head or body");
        double closest = Double.POSITIVE_INFINITY;
        for (var a : meshes(root).body.get("head").elements)
            for (var b : meshes(root).body.get("body").elements)
                closest = Math.min(closest, separation(volume(head,a,alpha),volume(body,b,alpha)));
        return Math.max(0,closest);
    }

    public static Vector3f direction(Display.ItemDisplay display,String bone,Path root){
        Element box=meshes(root).body.get(bone).elements.getFirst();
        return worldMatrix(display,1).rotateY((float)Math.PI).mul(box.rotation)
                .transformDirection(new Vector3f(0,-1,0)).normalize();
    }

    public static Vector3f boneDirection(Display.ItemDisplay display,Vector3f axis){
        return worldMatrix(display,1).transformDirection(axis).normalize();
    }

    public record Result(int penetrations, String worstPart, double deepest, double jointGap,
                         String worstJoint, double armTorsoDepth, double visibleJointGap) { }

    /**
     * Checks the sword's sampled mesh against the ten articulated visible body models.
     * The map keys are item model paths (for example {@code ronin_katana} and
     * {@code ronin_enderman_right_lower_arm}).
     */
    public static Result check(Map<String, Display.ItemDisplay> parts, Path projectRoot, float interpolation) {
        Display.ItemDisplay sword = parts.get(KATANA);
        if (sword == null) throw new IllegalArgumentException("Missing display: " + KATANA);
        MeshSet meshes = meshes(projectRoot);
        Matrix4f swordWorld = worldMatrix(sword, interpolation);
        Matrix4f worldToSword = new Matrix4f(swordWorld).invert();
        ArrayList<Sample> bladeSamples = new ArrayList<>(4096);
        appendSamples(bladeSamples, meshes.katana, swordWorld);

        int penetrations = 0;
        String worstPart = "";
        double deepest = 0;
        for (String part : BODY_PARTS) {
            Display.ItemDisplay display = parts.get("ronin_enderman_" + part);
            if (display == null) continue;
            Matrix4f bodyBase = worldMatrix(display, interpolation);
            for (Element box : meshes.body.get(part).elements) {
                Matrix4f localToWorld = new Matrix4f(bodyBase)
                        .rotateY((float) Math.PI)
                        .mul(box.rotation);
                Matrix4f worldToLocal = new Matrix4f(localToWorld).invert();
                float margin = localMargin(localToWorld, HIT_MARGIN);
                Vector3f local = new Vector3f();
                for (Sample sample : bladeSamples) {
                    Vector3f worldPoint = sample.point;
                    worldToLocal.transformPosition(worldPoint, local);
                    // The imported grip is six pixels long and centered on the
                    // hand. Permit grip/palm contact, never a blade/arm crossing.
                    if (sample.grip && part.equals("right_lower_arm") && local.y < PALM_CUTOFF_Y) continue;
                    float dx = Math.min(local.x - box.min.x, box.max.x - local.x);
                    float dy = Math.min(local.y - box.min.y, box.max.y - local.y);
                    float dz = Math.min(local.z - box.min.z, box.max.z - local.z);
                    float clearance = Math.min(dx, Math.min(dy, dz));
                    if (clearance > margin) {
                        penetrations++;
                        double depth = (clearance - margin) * minimumScale(localToWorld);
                        if (depth > deepest) {
                            deepest = depth;
                            Vector3f inSword = worldToSword.transformPosition(new Vector3f(worldPoint));
                            worstPart = part + "(armY=" + local.y + ",swordY=" + inSword.y + ")";
                        }
                    }
                }
            }
        }
        double jointGap = 0;
        double visibleJointGap=0;
        String worstJoint = "";
        for (String limb : List.of("right_arm", "left_arm", "right_leg", "left_leg")) {
            int split = limb.indexOf('_');
            String side = limb.substring(0, split), name = limb.substring(split + 1);
            var upper = parts.get("ronin_enderman_" + side + "_upper_" + name);
            var lower = parts.get("ronin_enderman_" + side + "_lower_" + name);
            if (upper != null && lower != null) {
                Vector3f end = worldMatrix(upper, interpolation).transformPosition(new Vector3f(0, -15 * PIXEL, 0));
                Vector3f joint = worldMatrix(lower, interpolation).transformPosition(new Vector3f());
                double gap = end.distance(joint);
                if(gap>jointGap){jointGap=gap;worstJoint=limb;}
                var upperBox=meshes.body.get(side+"_upper_"+name).elements.getFirst();
                var lowerBox=meshes.body.get(side+"_lower_"+name).elements.getFirst();
                visibleJointGap=Math.max(visibleJointGap,separation(
                        volume(upper,upperBox,interpolation),volume(lower,lowerBox,interpolation)));
            }
        }
        double armTorsoDepth=0;
        var torso=parts.get("ronin_enderman_body");
        if(torso!=null)for(var box:meshes.body.get("body").elements){
            Matrix4f inverse=worldMatrix(torso,interpolation).rotateY((float)Math.PI).mul(box.rotation).invert();
            for(String side:List.of("right","left")){
                var forearm=parts.get("ronin_enderman_"+side+"_lower_arm");
                if(forearm==null)continue;
                Matrix4f matrix=worldMatrix(forearm,interpolation);
                for(int sample=2;sample<30;sample++){
                    Vector3f point=matrix.transformPosition(new Vector3f(0,-sample*PIXEL/2,0));
                    inverse.transformPosition(point);
                    double depth=Math.min(Math.min(point.x-box.min.x,box.max.x-point.x),
                            Math.min(Math.min(point.y-box.min.y,box.max.y-point.y),Math.min(point.z-box.min.z,box.max.z-point.z)));
                    armTorsoDepth=Math.max(armTorsoDepth,depth);
                }
            }
        }
        return new Result(penetrations, worstPart, deepest, jointGap, worstJoint, armTorsoDepth,visibleJointGap);
    }

    private record Volume(Vector3f center,Vector3f[] axes,Vector3f extent) { }

    private static Volume volume(Display.ItemDisplay display,Element element,float alpha){
        Matrix4f matrix=worldMatrix(display,alpha).rotateY((float)Math.PI).mul(element.rotation);
        var center=matrix.transformPosition(new Vector3f(element.min).add(element.max).mul(.5f));
        var extent=new Vector3f(element.max).sub(element.min).mul(.5f);
        var axes=new Vector3f[]{matrix.transformDirection(new Vector3f(1,0,0)),
                matrix.transformDirection(new Vector3f(0,1,0)),matrix.transformDirection(new Vector3f(0,0,1))};
        extent.mul(axes[0].length(),axes[1].length(),axes[2].length());
        for(var axis:axes)axis.normalize();
        return new Volume(center,axes,extent);
    }

    /** SAT on the rendered cuboids: arc/chord endpoint offsets can mean overlap,
     * not a hole. A positive separating axis proves the visible bones detached. */
    private static double separation(Volume a,Volume b){
        var delta=new Vector3f(b.center).sub(a.center);
        double gap=0;
        for(var axis:a.axes)gap=Math.max(gap,separationOn(a,b,delta,axis));
        for(var axis:b.axes)gap=Math.max(gap,separationOn(a,b,delta,axis));
        for(var x:a.axes)for(var y:b.axes){
            var axis=new Vector3f(x).cross(y);
            if(axis.lengthSquared()>1e-8f)gap=Math.max(gap,separationOn(a,b,delta,axis.normalize()));
        }
        return gap;
    }

    private static double separationOn(Volume a,Volume b,Vector3f delta,Vector3f axis){
        float radius=0;
        for(int i=0;i<3;i++)radius+=a.extent.get(i)*Math.abs(a.axes[i].dot(axis))
                +b.extent.get(i)*Math.abs(b.axes[i].dot(axis));
        return Math.abs(delta.dot(axis))-radius;
    }

    private static Matrix4f worldMatrix(Display.ItemDisplay display, float interpolation) {
        Matrix4f transform = display.renderState().transformation()
                .get(display.calculateInterpolationProgress(interpolation)).getMatrixCopy();
        var position = display.getPosition(interpolation);
        return new Matrix4f().translation((float) position.x, (float) position.y, (float) position.z)
                .rotateY((float) Math.toRadians(-display.getYRot(interpolation)))
                .mul(transform);
    }

    private record Sample(Vector3f point, boolean grip) { }

    private static void appendSamples(List<Sample> output, Model model, Matrix4f displayMatrix) {
        Matrix4f itemFlip = new Matrix4f().rotationY((float) Math.PI);
        for (Element element : model.elements) {
            Matrix4f localToWorld = new Matrix4f(displayMatrix).mul(itemFlip).mul(element.rotation);
            Vector3f size = new Vector3f(element.max).sub(element.min);
            int nx = divisions(size.x), ny = divisions(size.y), nz = divisions(size.z);
            for (int ix = 0; ix <= nx; ix++) {
                float x = interpolate(element.min.x, element.max.x, ix, nx);
                for (int iy = 0; iy <= ny; iy++) {
                    float y = interpolate(element.min.y, element.max.y, iy, ny);
                    for (int iz = 0; iz <= nz; iz++) {
                        float z = interpolate(element.min.z, element.max.z, iz, nz);
                        // Only the authored handle/guard elements fit entirely
                        // below model Y=14; the blade starts at Y=12.5 and extends
                        // beyond it. Keep every blade sample in the collision test.
                        output.add(new Sample(localToWorld.transformPosition(new Vector3f(x, y, z)),
                                element.max.y <= 6 * PIXEL));
                    }
                }
            }
        }
    }

    private static int divisions(float span) {
        return Math.max(2, (int) Math.ceil(span / MAX_SAMPLE_STEP));
    }

    private static float interpolate(float min, float max, int index, int divisions) {
        return min + (max - min) * index / divisions;
    }

    private static float localMargin(Matrix4f transform, float worldMargin) {
        return worldMargin / Math.max(1.0e-6f, minimumScale(transform));
    }

    private static float minimumScale(Matrix4f transform) {
        Vector3f scale = transform.getScale(new Vector3f());
        return Math.min(scale.x, Math.min(scale.y, scale.z));
    }

    private static MeshSet meshes(Path projectRoot) {
        Path root = projectRoot.toAbsolutePath().normalize();
        MeshSet current = cachedMeshes;
        if (current != null && root.equals(cachedRoot)) return current;
        synchronized (MODEL_LOCK) {
            if (cachedMeshes != null && root.equals(cachedRoot)) return cachedMeshes;
            try {
                Path models = root.resolve("build/resources/main/assets/govnoshevanie2/models/item");
                try(var reader=Files.newBufferedReader(root.resolve("build/resources/main/assets/govnoshevanie2/items/ronin_katana.json"))){
                    JsonObject definition=JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("model");
                    if(!definition.get("type").getAsString().equals("minecraft:select")
                            ||!definition.get("property").getAsString().equals("minecraft:display_context"))
                        throw new IllegalStateException("Ronin display must resolve the authored rig independently of the player katana");
                    boolean authored=false;
                    for(var entry:definition.getAsJsonArray("cases")){
                        var branch=entry.getAsJsonObject();
                        if(branch.get("when").getAsString().equals("none"))
                            authored=branch.getAsJsonObject("model").get("model").getAsString().equals("govnoshevanie2:item/ronin_katana");
                    }
                    if(!authored||!definition.getAsJsonObject("fallback").get("model").getAsString().equals("govnoshevanie2:item/ronin_katana_player"))
                        throw new IllegalStateException("Rendered display/player katana model differs from its checked mesh");
                }
                Model katana = readModel(models.resolve(KATANA + ".json"));
                var body = new java.util.HashMap<String, Model>();
                for (String part : BODY_PARTS)
                    body.put(part, readModel(models.resolve("ronin_enderman_" + part + ".json")));
                cachedRoot = root;
                cachedMeshes = new MeshSet(katana, Map.copyOf(body));
                return cachedMeshes;
            } catch (IOException failure) {
                throw new IllegalStateException("Could not read Ronin model geometry under " + root, failure);
            }
        }
    }

    private static Model readModel(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path)) {
            JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
            for(var cube:json.getAsJsonArray("elements"))for(var face:cube.getAsJsonObject().getAsJsonObject("faces").entrySet()){
                String texture=face.getValue().getAsJsonObject().get("texture").getAsString();
                if(texture.startsWith("#")&&!json.getAsJsonObject("textures").has(texture.substring(1)))
                    throw new IllegalStateException("Unbound texture "+texture+" in "+path);
            }
            JsonArray source = json.getAsJsonArray("elements");
            ArrayList<Element> elements = new ArrayList<>(source.size());
            for (JsonElement value : source) {
                JsonObject box = value.getAsJsonObject();
                Vector3f min = point(box.getAsJsonArray("from"));
                Vector3f max = point(box.getAsJsonArray("to"));
                Matrix4f rotation = elementRotation(box);
                elements.add(new Element(min, max, rotation));
            }
            return new Model(List.copyOf(elements));
        }
    }

    /** Model pixels are centered at (8,8,8); element rotations use the same origin. */
    private static Vector3f point(JsonArray values) {
        return new Vector3f((values.get(0).getAsFloat() - 8) * PIXEL,
                (values.get(1).getAsFloat() - 8) * PIXEL,
                (values.get(2).getAsFloat() - 8) * PIXEL);
    }

    private static Matrix4f elementRotation(JsonObject box) {
        JsonObject rotation = box.getAsJsonObject("rotation");
        if (rotation == null || Math.abs(rotation.get("angle").getAsFloat()) < 1.0e-6f) return new Matrix4f();
        Vector3f origin = point(rotation.getAsJsonArray("origin"));
        Vector3f axis = switch (rotation.get("axis").getAsString()) {
            case "x" -> new Vector3f(1, 0, 0);
            case "y" -> new Vector3f(0, 1, 0);
            case "z" -> new Vector3f(0, 0, 1);
            default -> throw new IllegalArgumentException("Unsupported element rotation axis: " + rotation);
        };
        float angle = (float) Math.toRadians(rotation.get("angle").getAsFloat());
        Quaternionf quaternion = new Quaternionf().rotationAxis(angle, axis);
        return new Matrix4f().translation(origin).rotate(quaternion).translate(-origin.x, -origin.y, -origin.z);
    }

    private record Element(Vector3f min, Vector3f max, Matrix4f rotation) { }
    private record Model(List<Element> elements) { }
    private record MeshSet(Model katana, Map<String, Model> body) { }
}
