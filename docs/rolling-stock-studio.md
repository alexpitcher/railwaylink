# Rolling Stock Studio (#227, first deliverable)

A read-only, full-screen showroom for installed rolling stock. Open a siding in MTR's dashboard and press **Studio**.

## What it does
- Shows a formation on a model-railway diorama. Cabs go at the ends and trailers between them.
- Browses train families (`< >`, or arrow keys) instead of single car parts, and changes 1 to 12 cars (`- +`).
- Drag to orbit, right-drag to pan, scroll to zoom, `R` to reset, `Space` for auto-orbit, `Esc` to return to the siding.
- Starts on the siding's current train when it has one.
- Never spawns, changes or saves anything. There is no server code and no packet.

## Can Ponder host MTR's renderer? Yes
Tested on Minecraft 1.20.1, Forge 47.4.28, MTR 4.0.5 and Ponder 1.0.91.

- The stage is a `PonderScene` over its own `PonderLevel`, so Ponder provides the block world, camera and block rendering
  (`client/studio/StudioStage.java`). The draw sequence follows `PonderUI.renderScene`.
- The cars are drawn by one extra `PonderSceneElement`. In `renderLast` it queues MTR's cached models
  (`VehicleResource.getCachedVehicleResource`) and MTR's default 3D rail into MTR's `OptimizedRenderer`.
- Three things were needed:
  1. **Force the model load** (third argument `true`). Otherwise MTR loads one cache entry per tick and returns nothing.
  2. **Set the shader lights for screen space.** MTR's patched shader transforms normals into screen space, where up is -y.
  3. **Do not use `VehicleResource.queue`.** It schedules onto the world render pass.

## Dependency choice
Ponder 1.0.91 and Flywheel 1.0.5 are the versions Create 6.0.8 bundles. They are compile-only, pinned in
`gradle.properties`, not shipped in our jar, and optional in `mods.toml`. Without Ponder the Studio button is not added and
MTR's screens are unchanged. Development runs add them with `-Pponder` (or `-Pshowcase`).

## Testing
`./gradlew runClient -Pshowcase=studio` builds a test railway, clicks the real button on MTR's siding screen and walks the
viewer. For each train it photographs the stage with the cars hidden and shown, and fails unless they differ.
It loads two third-party packs (Class 378, Class 350) whose old `pack_format` is raised to 15 in the test copy only.

## Limitations
- Not yet tried with the Create 6.0.8 jar itself installed, only with standalone Ponder and Flywheel of the same versions.
- Verified only with software rendering. No real-GPU or shader-pack check yet.
- Doors stay closed. No door, light or sound preview, and no parts that MTR draws outside its optimized renderer
  (such as live destination displays).
- No search, fit warning, editing or Apply.
- Car roles are read from vehicle names. A pack with unusual names may show as several families or without cabs.
- A zoomed-in train can pass behind the title and the dock.
