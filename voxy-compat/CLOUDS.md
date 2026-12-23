# Native cloud argument capture (0.1.2)

The frame snapshot from `LevelRenderer.prepareTranslucents` remains the fallback
for OFF/skipped cloud preparation. It resets the effective height and height delta
each frame, so switching clouds off cannot reuse the previous frame's override.

`SkyCloudRendererMixin` observes the actual `CloudRenderer.prepare` arguments.
Call-site wrappers such as Sodium Extra change that call's height argument without
changing `LevelRenderState.cloudHeight`; capturing only the extracted state would
reconstruct clouds at 192.33 while an override renders them at 319.33.

The existing 80-byte uniform layout is retained: `SkyCloudCamera.w` is the effective
native height and `SkyCloudFog.y` is effective minus extracted height. Color,
camera, range, status and the clock also come from the actual native call when it
runs. Projection and fog data remain from the frame's extracted render state.
The parent shader must apply the height delta to the alternate-time sky branch.

The 0.1.2 addon replaces the older compatibility addon after a client restart;
the server resource pack alone cannot read a client's Sodium Extra setting.
The private client fixture compares framebuffer clouds against native rendering,
including the opposite time of day, and records the actual renderer arguments.
It also verifies that ordinary terrain remains unchanged.

The `--rain` check captures native weather over all four sky materials and
white/black/gray controls at four fixed animation times. The independent gray
control validates foreground/opacity recovery before sky pixels are compared.
Vanilla rain is blue; requiring neutral gray rain would reject correct vanilla
rendering. Full RGB and excess-red comparisons use the measured native color.
Version 0.1.0 reproduces red rain before sky markers; 0.1.2 preserves native
weather with less than 0.5/255 mean RGB error and no excess-red pixels.
