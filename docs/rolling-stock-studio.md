# Rolling Stock Studio (#227)

A full-screen showroom for installed rolling stock. Open a siding in MTR's dashboard and press **Edit**.

## What it does
- Opens from the siding screen's own **Selected Vehicle → Edit** button, showing the siding's current train.
- Shows a formation on a model-railway diorama. Cabs go at the ends and trailers between them.
- Browses train families (`< >`, or arrow keys) instead of single car parts, and changes the number of cars (`- +`).
- Search (magnifier, `/` or `Ctrl+F`) finds a family by any words in its name.
- Compares the train with the siding's rail length; track past the end of the siding is painted red.
- **Save** sends the same siding update as MTR's own picker, so MTR's limits and RailwayLink's edit guard apply. Nothing
  is sent until then, and leaving with unsaved changes asks first. **Cancel** goes back to the siding's train.
- **List** opens MTR's picker, for mixed trains the Studio can't build car by car.
- **Operator card**: when the train's name says who runs it, its name is shown with the operator's logo, taken from an
  installed sign pack's own logo sign. Without one, the operator's initials on the train's colour. No logo is bundled.
  When the pack links a Wikipedia article for the train, its first lines are shown (fetched from Wikipedia).
- **Inside** (`I`): stand in the train to judge the interior. `W`/`S` or scroll walk along it, drag to look, `Esc` steps out.
- **Night / day** (`N`): a navy sky with stars, dimmed scenery and glowing platform lamps; only a model's self-lit parts stay bright.
- **Effects** (`X`): soft ambient shadow, a model-railway depth of field, glow from lit windows and lamps, and a warm
  grade. They are the Studio's own shader, so they work with or without a shader pack. Turn them off to judge textures.
- **Moving / stationary** (`M`): the sleepers, lamp posts and planting roll past and the train's "in service" parts show,
  with its own MTR motor sound. Wheels do not turn. The sound has not been heard on a machine with audio yet.
- Drag to orbit, right-drag to pan, scroll to zoom, `R` to reset, `Space` for auto-orbit, `Esc` to leave.
- Never spawns vehicles itself and adds no server code or packet of its own.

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
An all-stock run (81 packs and the train add-ons of the BorderLink modpack) selected all 1,268 train families and none
reported a drawing error. It needed two sessions because of the memory fault fixed in 0.1.2.

`./gradlew runClient -Pshowcase=studio` builds a test railway, clicks the real button on MTR's siding screen and walks the
viewer. For each train it photographs the stage with the cars hidden and shown, and fails unless they differ.
It loads two third-party packs (Class 378, Class 350) whose old `pack_format` is raised to 15 in the test copy only.

## Limitations
- Not yet tried with the Create 6.0.8 jar itself installed, only with standalone Ponder and Flywheel of the same versions.
- With an Oculus shader pack on, MTR would hand the train to vanilla shaders, which draws nothing on a screen (0.1.1 had
  this fault). The Studio keeps MTR on its own shader while it draws. A shader pack's own effects do not reach the preview;
  the Effects button is the Studio's.
- Verified only with software rendering.
- Doors stay closed. No door, light or sound preview, and no parts that MTR draws outside its optimized renderer
  (such as live destination displays).
- No car-by-car editing.
- Because the owner of a single-player world is always an administrator, the "Not saved" message has not been seen in a
  client; the server's refusal is covered by `NativeEditGuardGameTests`.
- MTR 4.0.5 never frees a train model's graphics buffers, so memory grew with every different train seen, in the world as
  well as here. RailwayLink now frees them when MTR drops a model it has not drawn for a minute. In a test, the buffer count
  returned to its starting value after each of two batches of 120 trains. Train textures stay loaded, as all Minecraft
  textures do.
- Car roles are read from vehicle names. A pack with unusual names may show as several families or without cabs.
- A zoomed-in train can pass behind the title and the dock.
