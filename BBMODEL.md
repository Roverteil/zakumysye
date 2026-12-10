# BBModel engine

Backrooms loads Blockbench `.bbmodel` projects directly on the Minecraft 1.20.1 /
Forge 47.2.0 client. The engine does not use GeckoLib, GeckoMesh, mixins, or custom
shaders. Use the existing renderer and animation APIs before adding
model-specific code to the engine.

## Find the right code

| Task | Start here |
| --- | --- |
| Parse groups, cubes, meshes, UVs, clips, and display transforms | [`model/BBModelParser.java`](src/main/java/com/example/backrooms/client/bbmodel/model/BBModelParser.java), [`model/BBGeometry.java`](src/main/java/com/example/backrooms/client/bbmodel/model/BBGeometry.java) |
| Resolve textures, diagnose a resource reload, or inspect baked geometry | [`render/BBModelResources.java`](src/main/java/com/example/backrooms/client/bbmodel/render/BBModelResources.java), [`render/BBEmissiveTexture.java`](src/main/java/com/example/backrooms/client/bbmodel/render/BBEmissiveTexture.java), [`render/BBGeometry.java`](src/main/java/com/example/backrooms/client/bbmodel/render/BBGeometry.java) |
| Sample clips, blend transitions, or dispatch markers | [`animation/BBAnimator.java`](src/main/java/com/example/backrooms/client/bbmodel/animation/BBAnimator.java), [`animation/AnimationController.java`](src/main/java/com/example/backrooms/client/bbmodel/animation/AnimationController.java), [`animation/AnimationSampling.java`](src/main/java/com/example/backrooms/client/bbmodel/animation/AnimationSampling.java) |
| Render bones or add a layer | [`render/BBModelRenderer.java`](src/main/java/com/example/backrooms/client/bbmodel/render/BBModelRenderer.java), [`render/BBRenderLayer.java`](src/main/java/com/example/backrooms/client/bbmodel/render/BBRenderLayer.java) |
| Send or handle a server animation cue | [`BBAnimationNetwork.java`](src/main/java/com/example/backrooms/network/BBAnimationNetwork.java), [`BBAnimationTargets.java`](src/main/java/com/example/backrooms/client/bbmodel/BBAnimationTargets.java) |
| Integrate wearable armor | [`BBArmorItem.java`](src/main/java/com/example/backrooms/item/BBArmorItem.java), [`armor/`](src/main/java/com/example/backrooms/client/bbmodel/armor/) |
| Follow a working block and item integration | [`RealityAnchorVisuals.java`](src/main/java/com/example/backrooms/client/bbmodel/RealityAnchorVisuals.java), [`RealityAnchorItemVisual.java`](src/main/java/com/example/backrooms/client/bbmodel/RealityAnchorItemVisual.java) |

Keep renderer, resource, and animator references on the physical client. Common
code may store animation names and server start ticks and call the network helper,
but must not initialize a renderer or load a `.bbmodel` on a dedicated server.

## Add a model

1. Put the project in [`src/main/resources/assets/backrooms/bbmodels/`](src/main/resources/assets/backrooms/bbmodels/).
   Refer to it as `backrooms:bbmodels/<name>.bbmodel`, including the extension.
   The client reload listener discovers models automatically; use `F3+T` to reload
   an asset already on the running client's resource path.
2. Use unique, stable bone names. The parser resolves animation UUIDs to names;
   overrides and attachments also address bones by name. Blockbench 4.x embeds
   groups in `outliner`; 5.x stores group data in `groups` and references it
   from `outliner`. For pre-5.0 animation keys only, the parser flips position X
   and rotation X/Y. Do not apply those flips to geometry or Java overrides.
3. Author Y up and the front toward −Z. For a block, use Y=0 at the floor and
   center X/Z around 0 (typically −8 to +8). Sixteen Blockbench units make one
   Minecraft block. Cube `from`/`to` coordinates are model-space and rotate
   around the cube's `origin`; mesh `vertices` are relative to the mesh `origin`.
   Keep polygon faces convex and approximately planar; split concave faces in
   Blockbench. Preserve UVs by vertex ID and preserve the source winding when
   changing triangulation.
4. Embed PNGs or reference a PNG relative to the project or explicitly under
   `backrooms:textures/` or `backrooms:bbmodels/`. Local files take precedence
   over embedded data; update both copies when re-exporting an asset that ships
   both. A shared texture can go under `textures/bbmodels/` at the matching
   project-relative path if it also needs to be stitched into the block atlas.
   Absolute paths, traversal, and other namespaces are not loaded. Faces
   can reference textures by index or ID; per-texture `uv_width`/`uv_height`
   override the project `resolution`.

The reload listener prepares geometry and material batches once, uploads runtime
textures on apply, and releases stale textures. Rendering walks the baked bone
tree and transforms vertices; it does not parse JSON, triangulate faces, or
recompute flat normals. Triangles are emitted as `(a, b, c, c)` for the vanilla
quad buffers. A reload replaces model and clip objects: retain resource IDs, not
old `Loaded` references, and refresh or re-seek playback when the model changes.

### Choose the right emissive format

- **Ordinary PNG mask:** use a companion such as `panel_albedo.png` +
  `panel_emissive.png` (also `_e` or `_glow`), or declare a mask texture with
  `emissive: true`. Use matching UVs and ordinary alpha: 0 means no glow.
- **Blockbench `render_mode: "emissive"`:** this is a different alpha encoding.
  At reload, source alpha below 3/255 becomes transparent in both passes.
  All other pixels get an opaque base and glow alpha `255 - sourceAlpha`, with
  RGB and UVs unchanged. Do not invert an ordinary mask or paint the RA-1
  emitters opaque to compensate. Their low source alpha is intentional.
- Base geometry uses `entityCutoutNoCull`; `EmissiveLayer` draws a full-bright
  `entityTranslucentEmissive` pass. Supply RGB tint and alpha in the range
  0–1 to animate the glow. This pass does not emit world light. When alpha is
  zero, the base material still renders.

## Connect a renderer

Register block and entity renderers in a `Dist.CLIENT` subscriber for
`EntityRenderersEvent.RegisterRenderers` on the mod event bus. Example body
of a registration handler, with the type and providers supplied by your feature:

```java
event.registerBlockEntityRenderer(DEVICE_BLOCK_ENTITY.get(), context ->
    new BBBlockEntityRenderer<>(MODEL, this::animatorFor, this::overrideFor, this::layersFor));
event.registerEntityRenderer(DEVICE_ENTITY.get(), context ->
    new BBEntityRenderer<>(context, MODEL));
```

- [`BBBlockEntityRenderer`](src/main/java/com/example/backrooms/client/bbmodel/render/BBBlockEntityRenderer.java):
  set the block render shape to `ENTITYBLOCK_ANIMATED` if the renderer owns
  all visible geometry. The wrapper centers X/Z in the block, respects
  `BlockStateProperties.HORIZONTAL_FACING`, and passes through world light.
- [`BBEntityRenderer`](src/main/java/com/example/backrooms/client/bbmodel/render/BBEntityRenderer.java):
  puts a −Z-facing model at the entity origin and rotates it by entity yaw.
  Pass providers for animation, bone overrides, and layers, or override
  `prepare`/`applyRootTransform` for entity-specific behavior. This is a generic
  entity renderer, not a replacement for the full vanilla humanoid renderer.
- [`BBItemRenderer`](src/main/java/com/example/backrooms/client/bbmodel/render/BBItemRenderer.java):
  set `"parent": "builtin/entity"` in the item JSON and return the renderer
  from `IClientItemExtensions.getCustomRenderer()`. Construct it lazily, after
  the client render dispatcher exists. It checks Blockbench `display` /
  `display_settings` before Java fallbacks, can mirror right-hand transforms
  for missing left-hand entries, and centers unconfigured views using rest bounds.
- [`BoneAttachmentLayer`](src/main/java/com/example/backrooms/client/bbmodel/render/BoneAttachmentLayer.java):
  the callback receives the animated bone's local `PoseStack`. Missing and
  hidden bones are skipped. Do not retain the stack after the callback returns.

```java
var attachment = new BoneAttachmentLayer("socket", (poses, buffers, light, overlay) ->
    Minecraft.getInstance().getBlockRenderer()
        .renderSingleBlock(blockState, poses, buffers, light, overlay));
```

## Animate an instance

Keep one `BBAnimator` per animated instance, not one per renderer. With a world
timeline, use game ticks for start times and game time plus partial tick to sample
poses. First creation order is controller priority: later controllers override
only the bone channels they animate. Use separate tracks or deliberate priority
when two clips touch the same bone.

```java
// Set up once per instance, in priority order.
var animator = new BBAnimator();
var body = animator.controller("body");
var instruments = animator.controller("instruments");

// On state changes only. Use clip names present in this model.
body.play(model.clips().get("deploy"), now, 4);
instruments.play(model.clips().get("idle_powered"), now, 4);

// With current measurements, before each draw.
animator.update(now, this::onAnimationMarker);
BBAnimator.BoneOverride needle = (name, pose) -> {
    if ("gauge_needle".equals(name)) {
        var r = pose.rotation();
        pose.rotation(new Vec(r.x(), r.y(), r.z() + needleAngleRadians));
    }
};
List<BBRenderLayer> layers = List.of(new EmissiveLayer(0.8F, 0.95F, 1F, brightness));
```

- `play(clip, now, transitionTicks)` starts a new playback and blends from a
  snapshot of the outgoing controller, including if a previous blend was
  interrupted. `stop(now, transitionTicks)` fades back to the lower layers.
  `seek(clip, now, elapsed)` restores a phase without replaying past markers.
  Do not call `play` each frame or it will never advance.
- `loop` wraps; author matching endpoint poses for a seamless loop. Blockbench
  `hold` finishes but keeps the last pose. `once` releases its channels after
  the endpoint. Supported channels are numeric position, rotation, scale, and
  discrete visibility. Supported interpolation includes linear, step/constant,
  Catmull–Rom, and `easeIn`/`easeOut`/`easeInOut` families such as `Cubic` and
  `Back`. Unknown easing names fall back to linear. Molang, editor animation
  controllers, IK, and mesh deformation are not executed.
- In Java, use blocks for position offsets, radians for rotation deltas, and
  ticks for time. `BoneOverride` runs after controller sampling and before bone
  transforms. Keep it free of side effects: base, glow, and attachments may
  sample the same bone more than once. Do not keep a `BBAnimator.Pose` reference;
  the animator reuses that object. Hiding a bone also hides its descendants.
- `update(now, (controller, event) -> …)` dispatches `sound`, `particle`, and
  `timeline`/`instruction` markers once per crossing, per loop. `play` includes
  tick-zero markers. Nothing automatically plays a sound, spawns a particle,
  or runs script text. If events must fire off-screen, update from client ticks.
  Passing `null` consumes events without delivery; don't do that from a render
  pass if a tick listener still needs those events.

### Trigger from the server

Call `BBAnimationNetwork.triggerAnim(target, "body", "deploy", 4)` with a
`BlockEntity` or `Entity` on the server. It sends a cue to clients tracking
the chunk or entity. On the client, register the target type with
`BBAnimationTargets.registerBlock(type, Target.class, handler)` or
`registerEntity(type, Target.class, handler)`. The handler receives the
target and a `Trigger` containing controller, clip, server start tick, and
transition duration. Look up the clip on the client and ignore unknown names.
The packet is transient: use entity data or block entity update tags for
durable state and `seek` to reconstruct playback for late trackers.

The [Reality Anchor block](src/main/java/com/example/backrooms/block/RealityAnchorBlock.java)
starts folded. Right-click opens the GUI; the main switch drives `deploy` and `retract`.
Shift+right-click runs the decorative `controls_test` without changing the controls.
The client block-entity tick plays `sound` markers from these clips using their
synced start ticks. Set the marker's effect to a registered sound ID such as
`backrooms:reality_anchor.switch_on`.
For `controls_test` levers, `backrooms:reality_anchor.test_switch_N.down`
and `.up` (N = 1–3) select the click based on the lever's live position.

The decorative `deactivated_reality_anchor` uses the `backrooms:folded_anchor`
model loader. It bakes the same RA-1 project and textures into a static block
model at the end of `retract`, with all controls off and no emissive pass.
It has no block entity or separate mesh to export.

## Add 3D armor

Register a `BBArmorItem` in the item `DeferredRegister`:

```java
ITEMS.register("field_visor", () -> new BBArmorItem(
    ArmorMaterials.IRON, ArmorItem.Type.HELMET, new Item.Properties(),
    new ResourceLocation(Backrooms.MOD_ID, "bbmodels/field_visor.bbmodel")));
```

Use the following **root** bone names. Put animated details under the bound
root. The renderer aligns each root pivot to the corresponding vanilla
`ModelPart` and applies BBModel animation on top of the wearer's current pose.

| Equipment slot | Root bones |
| --- | --- |
| `HEAD` | `armorHead` |
| `CHEST` | `armorBody`, `armorRightArm`, `armorLeftArm` |
| `LEGS` | `armorRightLeg`, `armorLeftLeg`, optional `armorWaist` |
| `FEET` | `armorRightBoot`, `armorLeftBoot` |

Use one base atlas per slot: the vanilla armor pass supplies one
`VertexConsumer`. A missing model, no matching roots for the slot, or an
incompatible base atlas falls back to the original armor model. Forge copies the posed,
slot-filtered `HumanoidModel` onto the custom model, so crouching, swimming, and
arm motion do not need duplicate pose logic. `ArmorEmissiveRenderLayer` is
already registered for player skins and living renderers with humanoid models,
including armor stands. An optional final `BBArmorItem` constructor argument
specifies a normal-alpha glow mask for the same atlas UVs, replacing automatic
glow discovery for that item. Vanilla trim and dye layers are not remapped.

A clip named `idle` starts automatically. Override `BBArmorItemExtensions.animate`
and `onAnimationEvent` for custom playback, and supply that extension from
`initializeClient`. Pass suppliers for the resource IDs (as `BBArmorItem` does):
Forge can call `initializeClient` before the item's constructor assigns its
fields. Equipped armor and the inventory item are separate rendering paths.

## Verify changes

Run on JDK 17 from the project root:

```powershell
.\gradlew.bat bbModelParserRegression bbAnimationRegression bbModelTextureRegression
.\gradlew.bat check build
```

- **Parser:** covers both outliner styles, legacy animation signs, winding,
  per-face UVs, and the bundled RA-1 model. The 3,828 RA-1 triangles and 137
  shared animation keys were cross-checked against the author's GLB export.
  Use the `.bbmodel`, not the GLB, as the source for clip timing.
- **Animation:** covers sampling, overlapping controllers, interrupted blends,
  and marker delivery at loop boundaries.
- **Textures:** checks the RA-1 light texture from both embedded and external
  sources, including all three cyan cylinder bands and normal-alpha masks.

For a visual check, use a disposable client world. Place RA-1 facing different
directions, reverse it mid-motion, run the controls test, and check all three
cyan bands in daylight and darkness. Check the item in hand, in a frame, and
in the inventory. Reload resources and reconnect with the anchor retracted.
For armor changes, equip each slot on a player, armor stand, and humanoid mob;
check that animated parts and glow follow the base pose. A passing headless
test does not verify a specific shader pack.

| Symptom | Check first |
| --- | --- |
| Model is missing or uses the missing texture | Resource ID, casing, `.bbmodel` extension, external PNG precedence, and client reload log |
| Face is flipped or UVs are shifted | Cube vs. mesh coordinate space, source winding, vertex IDs, and per-texture UV size |
| Low-alpha geometry disappears | Explicit Blockbench emissive mode vs. ordinary PNG mask; inspect the prepared base and glow separately |
| Animation mirrors or keeps restarting | `meta.format_version`, time units, stable controller order, and whether `play` is called every frame |
| Marker never arrives | Whether `seek` or `update(now, null)` skipped it, and whether the animator updates while off-screen |
