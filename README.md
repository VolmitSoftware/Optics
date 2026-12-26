# Optics

Optics is a pure Java 25 library for portal geometry and projection: frames and rigid, similarity and affine transforms, aperture shape masks with a text grammar, a sampled animation model, a portal definition and registry API, and the scan, plate, occlusion, entity and view-stream machinery Wormholes uses to show one place through another. It has no Minecraft, Bukkit or mod-loader types and depends only on fastutil. Wormholes includes it as the `optics/` submodule and ships it inside every distribution.

Build with Java 25 from the repository root: `./gradlew build` compiles and tests, `./gradlew test` runs the tests alone, and `./gradlew publishToMavenLocal` installs `art.arcane:optics:<opticsVersion>` (see `gradle.properties`) in the local Maven repository.

Documentation lives on the Volmit wiki at `/optics`. The [Optics manual](https://github.com/VolmitSoftware/docs/blob/master/optics.md) covers transforms, shapes, animation, portals, crossing, projection, world views, entities, fidelity, ClientView and host interfaces. The [demonstrations](https://github.com/VolmitSoftware/docs/blob/master/optics/12-demonstrations.md) describe the standalone Paper demo plugin and its first-person renderer comparisons.

## Versions

The current version is the line `opticsVersion` in `gradle.properties`, always four numbers. JitPack builds a release from the git tag of the same name:

```groovy
repositories {
    maven { url = uri('https://jitpack.io') }
}

dependencies {
    implementation 'com.github.VolmitSoftware.Optics:optics:<version>'
}
```

To release, run `./bump.sh <version>`. It writes the new version into this repository and into the Wormholes and Adapt checkouts beside it. Commit and push, then tag that commit with the version itself, without a `v`, and push the tag.

`gravity/` holds the sources for turned gravity in Minecraft mods. Each mod compiles them for its own loader and Minecraft version. JitPack serves them as `com.github.VolmitSoftware.Optics:optics-gravity:<version>`, a jar with the `src` folder and `optics-gravity-overlays.json`, which lists the version folders for each Minecraft version in the order they apply.

## Skipping hidden openings

Call `ApertureOcclusion.hidden(eye, bounds, blocks)` before preparing a destination. Supply the opening's enclosing box in the eye's world. The callback should return true only for a loaded, fully opaque cube. Treat missing, stale, transparent and partial blocks as open.

For a reflected or transformed camera, use `hiddenBeyond(eye, bounds, point, normal, blocks)`. Supply a point on the exit and a unit normal pointing into the visible half-space, all in the same coordinates as the virtual eye. This excludes terrain clipped by the exit. Both methods limit block reads and return false if they cannot establish full coverage. Check again after camera, terrain or aperture changes.

See [LICENSE](LICENSE).
