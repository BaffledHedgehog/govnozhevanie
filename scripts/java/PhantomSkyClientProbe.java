import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import dev.govnoshevanie2.probe.OrdinarySkyFrameCapture;
import dev.govnoshevanie2.probe.PhantomSkySoundEvents;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Drives the real vanilla attack key and records framebuffer views without OS input. */
public final class PhantomSkyClientProbe implements ClientModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.phantomSkyWork"));
    private static final List<String> captures = new ArrayList<>();
    private final com.google.gson.JsonArray clockCaptures=new com.google.gson.JsonArray();
    private Minecraft minecraft;
    private String phase = "";
    private int age, phaseTicks, attackTicks, sunAttackTicks, moonAttackTicks, captureStage = -1;
    private boolean capturing, attackActive, duringCaptured, proxySeen, finished, moonStartCaptured;
    private boolean shortClickSent, shortHoldActive, shortHoldReleased;
    private boolean stoneAttackStarted;
    private int shortHoldTicks, stoneHitCount = -1, stoneHitsDuringHold = -1, stoneReleaseTicks;
    private int stoneSoundBaseline = -1;
    private int stoneHitsBy8 = -1, stoneHitsBy16 = -1, stoneHitsAfterRelease = -1;
    private int stoneHitsAfterReleaseGrace = -1;
    private int phantomShortSoundBaseline = -1, phantomShortSoundCount = -1, phantomShortMiningTicks = -1;
    private boolean phantomShortCadenceMatched;
    private int sunDamage = -1, moonDamage = -1;
    private String ordinaryCapturedPhase = "";
    private String glassCapturedPhase = "";
    private boolean glassCaptureBegun;
    private boolean glassGraphicsConfigured;
    private int ordinaryPass,ordinaryPassAge;
    private Identifier ordinaryOriginalGraph;
    private boolean ordinaryCaptureBegun;
    private boolean dataRowCaptureBegun;
    private boolean miningPairPending;
    private boolean sunWidePending;
    private int sunWideAge;
    private static final boolean ORDINARY_SKY_DIAGNOSTIC = Boolean.getBoolean("gv2.phantomSkyDiagnostic");

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[phantom-sky-client] waiting for server fixture");
    }

    private void tick(Minecraft client) {
        minecraft = client;
        if (finished) return;
        try {
            if (miningPairPending && OrdinarySkyFrameCapture.complete()) {
                Path screenshots = client.gameDirectory.toPath().resolve("screenshots");
                Files.copy(screenshots.resolve("phantom-sun-mining-after.png"),
                        screenshots.resolve("phantom-sun-during.png"), StandardCopyOption.REPLACE_EXISTING);
                captures.add("phantom-sun-during.png");
                miningPairPending = false; duringCaptured = true; capturing = false;
            }
            if (++age > 4_800) throw new AssertionError("client timeout phase=" + phase + " age=" + age);
            if (client.player == null || client.level == null) {
                if (age > 1600)
                    throw new AssertionError("private client did not enter the world; inspect shader/resource-pack log");
                return;
            }
            client.options.keyAttack.setDown(false);
            String next = readPhase();
            if (next.equals("failed")) throw new AssertionError("server fixture failed");
            if (!next.equals(phase)) { phase = next; phaseTicks = 0; }
            else phaseTicks++;

            if (phase.startsWith("glass_")) {
                boolean improved=Boolean.getBoolean("gv2.phantomSkyImprovedTransparency");
                if (!glassGraphicsConfigured) {
                    client.options.improvedTransparency().set(improved);
                    glassGraphicsConfigured=true;
                }
                if (client.options.improvedTransparency().get()!=improved)
                    throw new AssertionError("requested transparency mode was not applied");
                if (phaseTicks >= 40 && !phase.equals(glassCapturedPhase)) {
                    requireShaderPack(client);
                    if (!glassCaptureBegun) {
                        glassCaptureBegun = true;
                        OrdinarySkyFrameCapture.begin(phase.replace('_', '-'));
                    } else if (OrdinarySkyFrameCapture.complete()) {
                        captures.add(OrdinarySkyFrameCapture.beforeName());
                        captures.add(OrdinarySkyFrameCapture.afterName());
                        glassCapturedPhase = phase;
                        glassCaptureBegun = false;
                        writeCommand("glass_next");
                    }
                }
                if (!Files.exists(WORK.resolve("server-result.json"))) return;
            }
            if (phase.equals("stone_ready")) {
                if (!stoneAttackStarted && phaseTicks >= 30) {
                    BlockPos stoneTarget = new BlockPos(8, 281, 10);
                    if (!client.level.getBlockState(stoneTarget).is(Blocks.STONE))
                        throw new AssertionError("ordinary stone sound target did not arrive on the client");
                    if (client.player.getAbilities().instabuild
                            || !client.player.getMainHandItem().is(net.minecraft.world.item.Items.WOODEN_PICKAXE))
                        throw new AssertionError("stone audio fixture requires survival with a wooden pickaxe");
                    if (!(client.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit)
                            || !hit.getBlockPos().equals(stoneTarget))
                        throw new AssertionError("native crosshair does not hit the ordinary stone fixture: "
                                + client.hitResult);
                    if (client.gui.screen() != null)
                        throw new AssertionError("stone input unexpectedly has an open screen: "
                                + stoneDiagnostics(client, stoneTarget));
                    stoneAttackStarted = true;
                    stoneSoundBaseline = soundCount("minecraft:block.stone.hit");
                    attackActive = true;
                    attackTicks = 0;
                    client.options.keyAttack.setDown(true);
                    net.minecraft.client.KeyMapping.click(client.options.keyAttack.getDefaultKey());
                } else if (attackActive) {
                    client.options.keyAttack.setDown(true);
                    if (++attackTicks == 8) {
                        stoneHitsDuringHold = soundCount("minecraft:block.stone.hit") - stoneSoundBaseline;
                        stoneHitsBy8 = stoneHitsDuringHold;
                        if (stoneHitsBy8 < 1 || stoneHitsBy8 > 3)
                            throw new AssertionError("native stone attack has implausible hit count by tick 8: "
                                    + stoneHitsBy8 + "; " + stoneDiagnostics(client, new BlockPos(8, 281, 10)));
                    }
                    if (attackTicks == 16) {
                        stoneHitsBy16 = soundCount("minecraft:block.stone.hit") - stoneSoundBaseline;
                        if (stoneHitsBy16 < 3 || stoneHitsBy16 > 5 || stoneHitsBy16 <= stoneHitsBy8)
                            throw new AssertionError("native stone hit cadence by tick 16 is " + stoneHitsBy16
                                    + " after " + stoneHitsBy8 + " at tick 8; "
                                    + stoneDiagnostics(client, new BlockPos(8, 281, 10)));
                    }
                    if (attackTicks >= 16) {
                        client.options.keyAttack.setDown(false);
                        attackActive = false;
                    }
                } else if (stoneAttackStarted && !attackActive && ++stoneReleaseTicks == 2) {
                    int count = soundCount("minecraft:block.stone.hit") - stoneSoundBaseline;
                    stoneHitsAfterReleaseGrace = count;
                    if (count > stoneHitsBy16 + 1) throw new AssertionError("native stone attack played " + count
                            + " sounds by two ticks after release; expected at most one queued hit beyond "
                            + stoneHitsBy16 + "; "
                            + stoneDiagnostics(client, new BlockPos(8, 281, 10)));
                } else if (stoneAttackStarted && !attackActive && stoneReleaseTicks > 2 && stoneReleaseTicks >= 6) {
                    stoneHitsAfterRelease = soundCount("minecraft:block.stone.hit") - stoneSoundBaseline;
                    if (stoneHitsAfterRelease != stoneHitsAfterReleaseGrace
                            || stoneHitsAfterRelease > stoneHitsBy16 + 1)
                        throw new AssertionError("native stone hit count continued after the audio grace window: "
                                + stoneHitsAfterReleaseGrace + " at tick 2, " + stoneHitsAfterRelease + " at tick 6; "
                                + stoneDiagnostics(client, new BlockPos(8, 281, 10)));
                    if (client.gameMode.isDestroying() || !client.level.getBlockState(new BlockPos(8, 281, 10)).is(Blocks.STONE))
                        throw new AssertionError("stone attack did not stop with the target intact; "
                                + stoneDiagnostics(client, new BlockPos(8, 281, 10)));
                    stoneHitCount = stoneHitsAfterRelease;
                    writeCommand("stone_done");
                }
                return;
            }
            if (phase.equals("sun_short_click")) {
                if (!shortClickSent && phaseTicks >= 5) {
                    shortClickSent = true;
                    client.options.keyAttack.setDown(true);
                    net.minecraft.client.KeyMapping.click(client.options.keyAttack.getDefaultKey());
                    client.options.keyAttack.setDown(false);
                }
                return;
            }
            if (phase.equals("sun_short_hold")) {
                if (!shortHoldActive && !shortHoldReleased && phaseTicks >= 5) {
                    shortHoldActive = true;
                    shortHoldTicks = 0;
                    phantomShortSoundBaseline = soundCount("minecraft:block.stone.hit");
                    client.options.keyAttack.setDown(true);
                    net.minecraft.client.KeyMapping.click(client.options.keyAttack.getDefaultKey());
                } else if (shortHoldActive) {
                    client.options.keyAttack.setDown(true);
                    if (++shortHoldTicks >= 8) {
                        client.options.keyAttack.setDown(false);
                        shortHoldActive = false;
                        shortHoldReleased = true;
                        writeCommand("sun_short_release");
                    }
                }
                return;
            }
            if (phase.equals("sun_ready") && !phantomShortCadenceMatched) {
                var active = JsonParser.parseString(Files.readString(WORK.resolve("phantom-short-hold.json")))
                        .getAsJsonObject().get("active_ticks").getAsInt();
                phantomShortMiningTicks = active;
                phantomShortSoundCount = soundCount("minecraft:block.stone.hit") - phantomShortSoundBaseline;
                float nativeRate = stoneHitsBy16 / 16.0f;
                float expected = nativeRate * active;
                phantomShortCadenceMatched = Math.abs(phantomShortSoundCount - expected) <= 1.0f;
                if (!phantomShortCadenceMatched)
                    throw new AssertionError("phantom short-hold hit sounds " + phantomShortSoundCount
                            + " differ from measured native cadence " + nativeRate + "/tick over " + active
                            + " server mining ticks (expected about " + expected + "); "
                            + stoneDiagnostics(client, new BlockPos(8, 281, 10)));
            }

            if (phase.startsWith("ordinary_") && phaseTicks>=30) {
                if(!phase.equals(ordinaryCapturedPhase)){
                    ordinaryCapturedPhase=phase;ordinaryPass=1;ordinaryPassAge=0;
                    ordinaryOriginalGraph=net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT;
                    if(ordinaryOriginalGraph==null)throw new AssertionError("active end-of-frame graph is unexpectedly null");
                    net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT=null;
                }
                if(ORDINARY_SKY_DIAGNOSTIC){
                    if(ordinaryPass!=0){
                        if(OrdinarySkyFrameCapture.complete()){
                            captures.add(OrdinarySkyFrameCapture.beforeName());
                            captures.add(OrdinarySkyFrameCapture.afterName());
                            ordinaryCaptureBegun=false;ordinaryPassAge=0;
                            if(ordinaryPass==5){ordinaryPass=0;writeCommand("ordinary_next");}
                            else {
                                ordinaryPass++;
                                if(ordinaryPass==2)net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT=
                                        Identifier.fromNamespaceAndPath("phantom_sky_visual_fixture","post/diag_identity");
                                else if(ordinaryPass==3)net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT=
                                        Identifier.fromNamespaceAndPath("phantom_sky_visual_fixture","post/diag_phantom");
                                else if(ordinaryPass==4)net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT=
                                        Identifier.fromNamespaceAndPath("phantom_sky_visual_fixture","post/diag_laser");
                                else net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT=ordinaryOriginalGraph;
                            }
                        } else if(!ordinaryCaptureBegun && ++ordinaryPassAge>=8){
                            String[] names={"native","identity","phantom","laser","full"};
                            OrdinarySkyFrameCapture.begin("ordinary-"+phase.substring("ordinary_".length())
                                    +"-"+names[ordinaryPass-1]);
                            ordinaryCaptureBegun=true;
                        }
                        return;
                    }
                    if(!Files.exists(WORK.resolve("server-result.json")))return;
                } else {
                    if(!capturing && ordinaryPass!=0 && ++ordinaryPassAge>=8){
                        int currentPass=ordinaryPass;
                        String stem=phase.substring("ordinary_".length());
                        String[] names={"baseline","pack"};
                        capture("ordinary-"+stem+"-"+names[currentPass-1]+".png",()->{
                            ordinaryPassAge=0;
                            if(currentPass==names.length){
                                ordinaryPass=0;
                                writeCommand("ordinary_next");
                            } else {
                                ordinaryPass=currentPass+1;
                                net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT=ordinaryOriginalGraph;
                            }
                        });
                    }
                    if(ordinaryPass!=0||!Files.exists(WORK.resolve("server-result.json")))return;
                }
            }

            if (phase.equals("markers") && phaseTicks >= 40 && !capturing && captureStage < 0) {
                requireShaderPack(client);
                if (!dataRowCaptureBegun) {
                    dataRowCaptureBegun = true;
                    OrdinarySkyFrameCapture.begin("phantom-data-row");
                    return;
                }
                if (!OrdinarySkyFrameCapture.complete()) return;
                capture("phantom-sky-marker-safety.png", () -> {
                    captureStage = 0;
                    writeCommand("sun");
                });
                return;
            }
            if (phase.equals("sun_ready") && phaseTicks >= 25) {
                requirePickaxeModel(client);
                if (captureStage < 1 && !capturing) {
                    capture("phantom-sun-before.png", () -> {
                        captureStage = 1;
                        attackTicks = 0; duringCaptured = false; attackActive = true;
                        writeCommand("sun_attack");
                        client.options.keyAttack.setDown(true);
                        net.minecraft.client.KeyMapping.click(client.options.keyAttack.getDefaultKey());
                    });
                    return;
                }
                if (attackActive) {
                    client.options.keyAttack.setDown(true);
                    attackTicks++;
                    proxySeen |= clientProxyIsLight(client);
                    if (receivedMiningStage(client) >= 8 && !duringCaptured && !capturing) {
                        OrdinarySkyFrameCapture.begin("phantom-sun-mining");
                        miningPairPending = true; capturing = true;
                        return;
                    }
                    // The initial recipient-only target can arrive after the
                    // client starts holding attack on a busy test host.
                    if (attackTicks > 300) throw new AssertionError("native sun attack timed out; proxy_seen=" + proxySeen);
                }
                return;
            }
            if (phase.equals("sun_complete") && phaseTicks >= Integer.getInteger("gv2.phantomSunAfterDelay",2) && !capturing && captureStage < 2) {
                client.options.keyAttack.setDown(false);
                attackActive = false;
                sunDamage = client.player.getMainHandItem().getDamageValue();
                if (sunDamage != 1 && phaseTicks < 30) return;
                if (sunDamage != 1) throw new AssertionError("sun mining durability=" + sunDamage + ", expected 1");
                if (!duringCaptured) throw new AssertionError("missing sun mining framebuffer capture");
                if (!proxySeen) throw new AssertionError("vanilla client never observed the level-zero LIGHT proxy");
                sunAttackTicks = attackTicks;
                if (sunAttackTicks < 60) throw new AssertionError("Sun mined faster than its original 60 ticks: " + sunAttackTicks);
                capture("phantom-sun-after.png", () -> {
                    captureStage = 2;
                    if(Boolean.getBoolean("gv2.phantomSunWideCapture")){
                        client.player.setXRot(-45);sunWidePending=true;sunWideAge=0;
                    }else writeCommand("sun_after");
                });
                return;
            }
            if(phase.equals("sun_complete")&&sunWidePending&&!capturing&&++sunWideAge>=8){
                capture("phantom-sun-after-wide.png",()->{sunWidePending=false;writeCommand("sun_after");});
                return;
            }
            if (phase.equals("sun_return_night") && phaseTicks >= 35 && !capturing && captureStage < 3) {
                capture("phantom-sun-return-night.png", () -> {
                    captureStage = 3;
                    writeCommand("moon");
                });
                return;
            }
            if (phase.equals("moon_ready") && phaseTicks >= 25) {
                requirePickaxeModel(client);
                if (captureStage < 4 && !capturing) {
                    capture("phantom-moon-before.png", () -> {
                        captureStage = 4;
                        attackTicks = 0; duringCaptured = false; attackActive = true;
                        writeCommand("moon_attack");
                        client.options.keyAttack.setDown(true);
                        net.minecraft.client.KeyMapping.click(client.options.keyAttack.getDefaultKey());
                    });
                    return;
                }
                if (attackActive) {
                    client.options.keyAttack.setDown(true);
                    attackTicks++;
                    proxySeen |= clientProxyIsLight(client);
                    if (attackTicks >= 1 && !moonStartCaptured && !capturing) {
                        capture("phantom-moon-start.png", () -> moonStartCaptured = true);
                        return;
                    }
                    if (receivedMiningStage(client) >= 8 && !duringCaptured && !capturing) {
                        capture("phantom-moon-during.png", () -> duringCaptured = true);
                        return;
                    }
                    if (attackTicks > 300) throw new AssertionError("native moon attack timed out; proxy_seen=" + proxySeen);
                }
                return;
            }
            if (phase.equals("moon_complete") && phaseTicks >= 2 && !capturing && captureStage < 5) {
                client.options.keyAttack.setDown(false);
                attackActive = false;
                moonDamage = client.player.getMainHandItem().getDamageValue();
                if (moonDamage != 2 && phaseTicks < 30) return;
                if (moonDamage != 2) throw new AssertionError("moon mining durability=" + moonDamage + ", expected 2");
                if (!duringCaptured) throw new AssertionError("missing moon mining framebuffer capture");
                if (!proxySeen) throw new AssertionError("vanilla client never observed the level-zero LIGHT proxy");
                moonAttackTicks = attackTicks;
                if (moonAttackTicks < 60) throw new AssertionError("Moon mined faster than its original 60 ticks: " + moonAttackTicks);
                capture("phantom-moon-after.png", () -> {
                    captureStage = 5;
                    writeCommand("moon_after");
                });
                return;
            }
            if (phase.equals("moon_return_day") && phaseTicks >= 35 && !capturing && captureStage < 6) {
                capture("phantom-moon-return-day.png", () -> {
                    captureStage = 6;
                    JsonObject result = successfulResult();
                    try { writeAtomically(WORK.resolve("result.json"), result.toString()); }
                    catch (Exception error) { throw new RuntimeException("pre-finish result write failed", error); }
                    writeCommand("finish");
                });
            }
            if (Files.exists(WORK.resolve("server-result.json"))) {
                var serverResult = JsonParser.parseString(Files.readString(WORK.resolve("server-result.json"))).getAsJsonObject();
                if (!serverResult.get("passed").getAsBoolean()) throw new AssertionError("server fixture result failed: " + serverResult);
                if (!glassCapturedPhase.isEmpty()) {
                    JsonObject glass = new JsonObject();
                    int expectedCaptures = serverResult.get("phases").getAsInt() * 2;
                    glass.addProperty("passed", captures.size() == expectedCaptures);
                    glass.addProperty("expected_captures", expectedCaptures);
                    glass.addProperty("glass_sky", true);
                    glass.addProperty("same_camera_three_stages", true);
                    glass.addProperty("before_after_same_render", true);
                    glass.add("framebuffer_captures", new com.google.gson.Gson().toJsonTree(captures));
                    finish(glass);
                    return;
                }
                if (!ordinaryCapturedPhase.isEmpty()) {
                    JsonObject ordinary = new JsonObject();
                    if (ORDINARY_SKY_DIAGNOSTIC)
                        ordinary.addProperty("diagnostic_captures_complete", captures.size() == 10);
                    else ordinary.addProperty("passed", captures.size() == 18);
                    ordinary.addProperty("ordinary_sky_only", true);
                    ordinary.addProperty("paired_phases", ORDINARY_SKY_DIAGNOSTIC ? 1 : 9);
                    ordinary.addProperty("baseline", "END_OF_FRAME_POST_EFFECT=null");
                    ordinary.addProperty("graph_settle_frames", 8);
                    if (ORDINARY_SKY_DIAGNOSTIC) ordinary.addProperty("before_after_same_render", true);
                    ordinary.addProperty("pack_graph_restored", true);
                    ordinary.add("framebuffer_captures", new com.google.gson.Gson().toJsonTree(captures));
                    finish(ordinary);
                    return;
                }
                finish(successfulResult());
            }
        } catch (Throwable failure) { fail(client, failure); }
    }

    private void requireShaderPack(Minecraft client) {
        var shader = Identifier.fromNamespaceAndPath("govnoshevanie2", "shaders/post/phantom_sky.fsh");
        var endOfFrame = Identifier.fromNamespaceAndPath("minecraft", "post_effect/end_of_frame.json");
        var marker = Identifier.fromNamespaceAndPath("govnoshevanie2", "textures/block/day_sky_block.png");
        if (client.getResourceManager().getResource(shader).isEmpty())
            throw new AssertionError("server resource pack did not load phantom_sky shader");
        if (client.getResourceManager().getResource(marker).isEmpty())
            throw new AssertionError("server resource pack did not load day marker texture");
        try (var input = client.getResourceManager().getResource(endOfFrame).orElseThrow().open()) {
            String effectJson = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (!effectJson.contains("govnoshevanie2:post/phantom_sky"))
                throw new AssertionError("resource-pack end_of_frame effect does not include phantom sky pass");
        } catch (java.io.IOException error) {
            throw new AssertionError("could not read active end_of_frame effect", error);
        }
    }

    private JsonObject successfulResult() {
        JsonObject result = new JsonObject();
        result.addProperty("passed", sunDamage == 1 && moonDamage == 2 && proxySeen
                && captures.size() == (Boolean.getBoolean("gv2.phantomSunWideCapture")?11:10)
                && stoneHitsBy8 >= 1 && stoneHitsBy16 > stoneHitsBy8
                && stoneHitsAfterReleaseGrace <= stoneHitsBy16 + 1
                && stoneHitsAfterRelease == stoneHitsAfterReleaseGrace && phantomShortCadenceMatched
                && shortClickSent && shortHoldReleased);
        result.addProperty("native_attack_ticks_sun", sunAttackTicks);
        result.addProperty("native_attack_ticks_moon", moonAttackTicks);
        result.addProperty("sun_durability", sunDamage);
        result.addProperty("moon_durability", moonDamage);
        result.addProperty("proxy_seen_as_level_zero_light", proxySeen);
        result.addProperty("ordinary_stone_hit_sounds_during_short_hold", stoneHitCount);
        result.addProperty("ordinary_stone_hit_sounds_by_hold_tick_8", stoneHitsBy8);
        result.addProperty("ordinary_stone_hit_sounds_by_hold_tick_16", stoneHitsBy16);
        result.addProperty("ordinary_stone_hit_sounds_after_release_grace", stoneHitsAfterReleaseGrace);
        result.addProperty("ordinary_stone_hit_sounds_after_release", stoneHitsAfterRelease);
        result.addProperty("phantom_short_hold_server_mining_ticks", phantomShortMiningTicks);
        result.addProperty("phantom_short_hold_sound_count", phantomShortSoundCount);
        result.addProperty("phantom_short_hold_native_cadence_matched", phantomShortCadenceMatched);
        result.addProperty("native_short_click_tested", shortClickSent);
        result.addProperty("native_short_hold_release_tested", shortHoldReleased);
        result.addProperty("sky_resources_loaded", true);
        result.add("client_clock_captures",clockCaptures);
        result.add("framebuffer_captures", new com.google.gson.Gson().toJsonTree(captures));
        return result;
    }

    private static int soundCount(String identifier) {
        return identifier.equals("minecraft:block.stone.hit") ? PhantomSkySoundEvents.stoneHitCount() : 0;
    }

    private static String stoneDiagnostics(Minecraft client, BlockPos target) {
        return "screen=" + client.gui.screen() + ", overlay=" + client.gui.overlay()
                + ", destroying=" + client.gameMode.isDestroying() + ", destroyStage=" + client.gameMode.getDestroyStage()
                + ", targetState=" + client.level.getBlockState(target) + ", hitResult=" + client.hitResult
                + ", attackDown=" + client.options.keyAttack.isDown()
                + ", soundIds=" + PhantomSkySoundEvents.soundIdentifiers();
    }

    private void requirePickaxeModel(Minecraft client) {
        var expected = Identifier.fromNamespaceAndPath("govnoshevanie2", "phantom_pickaxe");
        var actual = client.player.getMainHandItem().get(DataComponents.ITEM_MODEL);
        if (!expected.equals(actual)) throw new AssertionError("phantom pickaxe model missing on vanilla client: " + actual);
    }

    private boolean clientProxyIsLight(Minecraft client) {
        var pos = BlockPos.containing(client.player.getEyePosition().add(client.player.getLookAngle().scale(4)));
        if (!client.level.hasChunkAt(pos)) return false;
        var state = client.level.getBlockState(pos);
        return state.is(Blocks.LIGHT) && state.getValue(BlockStateProperties.LEVEL) == 0;
    }

    private int receivedMiningStage(Minecraft client) {
        int[] stage = {-1};
        for (var entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof net.minecraft.world.entity.Display.TextDisplay display)
                    || display.textRenderState() == null) continue;
            display.textRenderState().text().visit((style, text) -> {
                var color = style.getColor();
                if (color != null && (color.getValue() >>> 8) == 0xE703)
                    stage[0] = color.getValue() & 255;
                return java.util.Optional.<Void>empty();
            }, net.minecraft.network.chat.Style.EMPTY);
        }
        return stage[0];
    }

    private String readPhase() {
        try { return JsonParser.parseString(Files.readString(WORK.resolve("phase.json")))
                .getAsJsonObject().get("phase").getAsString(); }
        catch (Exception ignored) { return "waiting"; }
    }

    private void capture(String name, Runnable after) {
        var holder=minecraft.level.registryAccess().get(net.minecraft.world.clock.WorldClocks.OVERWORLD).orElseThrow();
        net.minecraft.world.clock.ClockInstance clock=minecraft.level.clockManager().getInstance(holder);
        var frame=new JsonObject();frame.addProperty("capture",name);frame.addProperty("clock_ticks",clock.totalTicks());
        frame.addProperty("clock_rate",clock.rate());frame.addProperty("yaw",minecraft.player.getYRot());frame.addProperty("pitch",minecraft.player.getXRot());
        frame.addProperty("sun_angle",minecraft.level.environmentAttributes().getValue(
                net.minecraft.world.attribute.EnvironmentAttributes.SUN_ANGLE,minecraft.player.getEyePosition()));
        frame.addProperty("moon_angle",minecraft.level.environmentAttributes().getValue(
                net.minecraft.world.attribute.EnvironmentAttributes.MOON_ANGLE,minecraft.player.getEyePosition()));
        clockCaptures.add(frame);
        try { Files.writeString(WORK.resolve("client-clock-captures.json"),clockCaptures.toString()); }
        catch(Exception failure){throw new RuntimeException(failure);}
        capturing = true;
        OrdinarySkyFrameCapture.beginAfter(name, () -> {
                    capturing = false;
                    captures.add(name);
                    after.run();
                });
    }

    private void writeCommand(String command) {
        try { writeAtomically(WORK.resolve("command.txt"), command); }
        catch (Exception error) { throw new RuntimeException("fixture command write failed", error); }
    }

    private void finish(JsonObject result) {
        if (finished) return;
        finished = true;
        minecraft.options.keyAttack.setDown(false);
        try { writeAtomically(WORK.resolve("result.json"), result.toString()); }
        catch (Exception error) { System.err.println("[phantom-sky-client] result write failed: " + error); }
        System.out.println("[phantom-sky-client] " + result);
        minecraft.stop();
    }

    private void fail(Minecraft client, Throwable failure) {
        if (finished) return;
        client.options.keyAttack.setDown(false);
        try {
            JsonObject result = new JsonObject();
            result.addProperty("passed", false); result.addProperty("phase", phase);
            result.addProperty("age_ticks", age); result.addProperty("reason", failure.toString());
            result.addProperty("proxy_seen_as_level_zero_light", proxySeen);
            result.add("framebuffer_captures", new com.google.gson.Gson().toJsonTree(captures));
            writeAtomically(WORK.resolve("result.json"), result.toString());
            writeCommand("fail");
        } catch (Exception writeFailure) { failure.addSuppressed(writeFailure); }
        failure.printStackTrace();
        finished = true;
        client.stop();
    }

    private static void writeAtomically(Path target, String contents) throws Exception {
        Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(temporary, contents);
        for(int attempt=0;;attempt++) {
            try {
                try { Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
                catch(java.nio.file.AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING);
                }
                break;
            } catch(java.nio.file.AccessDeniedException busy) {
                if(attempt>=9)throw busy;
                Thread.sleep(10); // Windows may briefly lock the fixture handoff file.
            }
        }
    }
}
